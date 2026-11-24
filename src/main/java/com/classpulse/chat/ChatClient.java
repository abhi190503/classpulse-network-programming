package com.classpulse.chat;

import java.io.BufferedReader;
import java.io.BufferedWriter;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.OutputStreamWriter;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicBoolean;

/** TCP client used by both the Swing interface and automated integration tests. */
public final class ChatClient implements AutoCloseable {
    public static final int DEFAULT_CONNECT_TIMEOUT_MILLIS = 5_000;

    private final Listener listener;
    private final Object writerLock = new Object();
    private final AtomicBoolean connected = new AtomicBoolean();
    private final AtomicBoolean disconnectReported = new AtomicBoolean(true);

    private volatile Socket socket;
    private volatile BufferedReader reader;
    private volatile BufferedWriter writer;
    private volatile Thread receiverThread;
    private volatile String username;

    public ChatClient(Listener listener) {
        this.listener = Objects.requireNonNull(listener, "Listener is required");
    }

    public void connect(String host, int port, String requestedUsername) throws IOException {
        connect(host, port, requestedUsername, DEFAULT_CONNECT_TIMEOUT_MILLIS);
    }

    /** Connects and completes the username handshake. Call this method outside the Swing EDT. */
    public synchronized void connect(
            String host, int port, String requestedUsername, int connectTimeoutMillis) throws IOException {
        if (connected.get() || socket != null) {
            throw new IllegalStateException("Client is already connected or connecting");
        }
        String validHost = Objects.requireNonNull(host, "Server address is required").trim();
        if (validHost.isEmpty()) {
            throw new IllegalArgumentException("Server address cannot be empty");
        }
        if (port < 1 || port > 65_535) {
            throw new IllegalArgumentException("Port must be between 1 and 65535");
        }
        if (connectTimeoutMillis < 1) {
            throw new IllegalArgumentException("Connection timeout must be positive");
        }
        String validUsername = ChatProtocol.validateUsername(requestedUsername);

        Socket newSocket = new Socket();
        try {
            newSocket.connect(new InetSocketAddress(validHost, port), connectTimeoutMillis);
            newSocket.setKeepAlive(true);
            newSocket.setTcpNoDelay(true);
            newSocket.setSoTimeout(connectTimeoutMillis);

            BufferedReader newReader = new BufferedReader(
                    new InputStreamReader(newSocket.getInputStream(), StandardCharsets.UTF_8));
            BufferedWriter newWriter = new BufferedWriter(
                    new OutputStreamWriter(newSocket.getOutputStream(), StandardCharsets.UTF_8));
            socket = newSocket;
            reader = newReader;
            writer = newWriter;
            username = validUsername;

            writeLine(ChatProtocol.JOIN + validUsername);
            String response = ChatProtocol.readLine(newReader);
            if (response == null) {
                throw new IOException("Server closed the connection during sign-in");
            }
            if (response.startsWith(ChatProtocol.ERROR)) {
                throw new IOException(response.substring(ChatProtocol.ERROR.length()));
            }
            if (!response.equals(ChatProtocol.WELCOME + validUsername)) {
                throw new IOException("Server returned an invalid sign-in response");
            }

            newSocket.setSoTimeout(0);
            disconnectReported.set(false);
            connected.set(true);
            Thread newReceiver = Thread.ofPlatform()
                    .name("chat-receiver-" + validUsername)
                    .daemon(true)
                    .unstarted(this::receiveMessages);
            receiverThread = newReceiver;
            newReceiver.start();
            listener.onConnected(validUsername);
        } catch (IOException | RuntimeException exception) {
            resetConnection(newSocket);
            throw exception;
        }
    }

    public boolean isConnected() {
        return connected.get();
    }

    public String getUsername() {
        return username;
    }

    public void sendMessage(String message) throws IOException {
        if (!connected.get()) {
            throw new IllegalStateException("Client is not connected");
        }
        String validMessage = ChatProtocol.validateMessage(message);
        try {
            writeLine(ChatProtocol.MESSAGE + validMessage);
        } catch (IOException exception) {
            disconnectInternal("Connection lost", exception, false);
            throw exception;
        }
    }

    private void receiveMessages() {
        String disconnectReason = "Server closed the connection";
        Throwable cause = null;
        try {
            String line;
            while (connected.get() && (line = ChatProtocol.readLine(reader)) != null) {
                handleServerLine(line);
            }
        } catch (IOException exception) {
            if (connected.get()) {
                disconnectReason = "Connection lost: " + exception.getMessage();
                cause = exception;
            } else {
                disconnectReason = "Disconnected";
            }
        } finally {
            if (Thread.currentThread() == receiverThread) {
                disconnectInternal(disconnectReason, cause, false);
            }
        }
    }

    private void handleServerLine(String line) {
        if (line.startsWith(ChatProtocol.MESSAGE)) {
            String content = line.substring(ChatProtocol.MESSAGE.length());
            int separator = content.indexOf('\t');
            if (separator > 0) {
                listener.onMessage(content.substring(0, separator), content.substring(separator + 1));
            } else {
                listener.onError("Received malformed message from server", null);
            }
        } else if (line.startsWith(ChatProtocol.SYSTEM)) {
            listener.onSystemMessage(line.substring(ChatProtocol.SYSTEM.length()));
        } else if (line.startsWith(ChatProtocol.ERROR)) {
            listener.onError(line.substring(ChatProtocol.ERROR.length()), null);
        } else {
            listener.onError("Received unknown response from server", null);
        }
    }

    private void writeLine(String line) throws IOException {
        synchronized (writerLock) {
            BufferedWriter activeWriter = writer;
            if (activeWriter == null) {
                throw new IOException("Connection is not available");
            }
            activeWriter.write(line);
            activeWriter.newLine();
            activeWriter.flush();
        }
    }

    public void disconnect() {
        disconnectInternal("Disconnected", null, true);
    }

    private void disconnectInternal(String reason, Throwable cause, boolean sendQuit) {
        boolean wasConnected = connected.getAndSet(false);
        Thread activeReceiver = receiverThread;
        if (sendQuit && wasConnected) {
            try {
                writeLine(ChatProtocol.QUIT);
            } catch (IOException ignored) {
                // Closing the socket below is sufficient when the peer has already disappeared.
            }
        }
        resetConnection(socket);
        if (activeReceiver != null && activeReceiver != Thread.currentThread()) {
            activeReceiver.interrupt();
        }
        if (wasConnected && disconnectReported.compareAndSet(false, true)) {
            listener.onDisconnected(reason);
            if (cause != null) {
                listener.onError(reason, cause);
            }
        }
    }

    private synchronized void resetConnection(Socket socketToClose) {
        if (socketToClose != null) {
            try {
                socketToClose.close();
            } catch (IOException ignored) {
                // Best-effort cleanup.
            }
        }
        socket = null;
        reader = null;
        writer = null;
        receiverThread = null;
        username = null;
        connected.set(false);
    }

    @Override
    public void close() {
        disconnect();
    }

    /** Receives connection and message events on networking threads. */
    public interface Listener {
        default void onConnected(String username) {
        }

        default void onMessage(String username, String message) {
        }

        default void onSystemMessage(String message) {
        }

        default void onDisconnected(String reason) {
        }

        default void onError(String message, Throwable cause) {
        }
    }
}
