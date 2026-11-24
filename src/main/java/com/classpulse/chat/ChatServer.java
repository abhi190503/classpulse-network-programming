package com.classpulse.chat;

import java.io.BufferedReader;
import java.io.BufferedWriter;
import java.io.Closeable;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.OutputStreamWriter;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Multi-client TCP classroom chat server.
 *
 * <p>The server uses a small UTF-8, newline-delimited protocol. A client first sends
 * {@code JOIN<TAB>username}, then sends {@code MESSAGE<TAB>text} lines, and may finish with
 * {@code QUIT}. Server responses are {@code WELCOME}, {@code MESSAGE}, {@code SYSTEM}, or
 * {@code ERROR} lines.</p>
 */
public final class ChatServer implements AutoCloseable {
    public static final int DEFAULT_PORT = 5001;

    private final int requestedPort;
    private final ConcurrentHashMap<String, ClientConnection> clients = new ConcurrentHashMap<>();
    private final AtomicBoolean running = new AtomicBoolean();

    private volatile ServerSocket serverSocket;
    private volatile ExecutorService acceptExecutor;
    private volatile ExecutorService clientExecutor;

    public ChatServer() {
        this(DEFAULT_PORT);
    }

    /** Port {@code 0} asks the operating system to allocate an ephemeral test port. */
    public ChatServer(int port) {
        if (port < 0 || port > 65_535) {
            throw new IllegalArgumentException("Port must be between 0 and 65535");
        }
        this.requestedPort = port;
    }

    /** Starts accepting clients and returns immediately. */
    public synchronized void start() throws IOException {
        if (running.get()) {
            throw new IllegalStateException("Chat server is already running");
        }

        ServerSocket socket = new ServerSocket();
        ExecutorService newAcceptExecutor = null;
        ExecutorService newClientExecutor = null;
        try {
            socket.setReuseAddress(true);
            socket.bind(new InetSocketAddress(requestedPort));
            newAcceptExecutor = Executors.newSingleThreadExecutor(
                    Thread.ofPlatform().name("chat-acceptor").daemon(true).factory());
            newClientExecutor = Executors.newCachedThreadPool(
                    Thread.ofPlatform().name("chat-client-", 0).daemon(true).factory());

            serverSocket = socket;
            acceptExecutor = newAcceptExecutor;
            clientExecutor = newClientExecutor;
            running.set(true);
            acceptExecutor.execute(this::acceptClients);
        } catch (IOException | RuntimeException exception) {
            running.set(false);
            closeQuietly(socket);
            shutdownExecutor(newAcceptExecutor);
            shutdownExecutor(newClientExecutor);
            serverSocket = null;
            acceptExecutor = null;
            clientExecutor = null;
            throw exception;
        }
    }

    public boolean isRunning() {
        return running.get();
    }

    /** Returns the bound port, including the OS-selected port when constructed with port 0. */
    public int getPort() {
        ServerSocket socket = serverSocket;
        if (socket == null || !socket.isBound()) {
            throw new IllegalStateException("Chat server has not been started");
        }
        return socket.getLocalPort();
    }

    public int getConnectedClientCount() {
        return clients.size();
    }

    public Set<String> getConnectedUsernames() {
        return Set.copyOf(clients.keySet());
    }

    private void acceptClients() {
        while (running.get()) {
            try {
                Socket clientSocket = serverSocket.accept();
                clientSocket.setKeepAlive(true);
                clientSocket.setTcpNoDelay(true);
                try {
                    clientExecutor.execute(() -> handleClient(clientSocket));
                } catch (RejectedExecutionException exception) {
                    closeQuietly(clientSocket);
                    if (running.get()) {
                        throw exception;
                    }
                }
            } catch (IOException exception) {
                if (running.get()) {
                    System.err.println("Chat server accept failed: " + exception.getMessage());
                }
            } catch (RejectedExecutionException exception) {
                if (running.get()) {
                    System.err.println("Chat server could not start a client handler: " + exception.getMessage());
                }
            }
        }
    }

    private void handleClient(Socket socket) {
        ClientConnection connection = null;
        String username = null;
        try {
            connection = new ClientConnection(socket);
            String joinLine = ChatProtocol.readLine(connection.reader);
            if (joinLine == null || !joinLine.startsWith(ChatProtocol.JOIN)) {
                connection.send(ChatProtocol.ERROR + "The first command must provide a username");
                return;
            }

            try {
                username = ChatProtocol.validateUsername(joinLine.substring(ChatProtocol.JOIN.length()));
            } catch (IllegalArgumentException exception) {
                connection.send(ChatProtocol.ERROR + exception.getMessage());
                return;
            }

            connection.username = username;
            if (clients.putIfAbsent(username, connection) != null) {
                connection.send(ChatProtocol.ERROR + "Username is already in use");
                return;
            }

            connection.send(ChatProtocol.WELCOME + username);
            broadcast(ChatProtocol.SYSTEM + username + " joined the classroom");

            String line;
            while (running.get() && (line = ChatProtocol.readLine(connection.reader)) != null) {
                if (ChatProtocol.QUIT.equals(line)) {
                    break;
                }
                if (!line.startsWith(ChatProtocol.MESSAGE)) {
                    connection.send(ChatProtocol.ERROR + "Unknown chat command");
                    continue;
                }

                try {
                    String message = ChatProtocol.validateMessage(
                            line.substring(ChatProtocol.MESSAGE.length()));
                    broadcast(ChatProtocol.MESSAGE + username + "\t" + message);
                } catch (IllegalArgumentException exception) {
                    connection.send(ChatProtocol.ERROR + exception.getMessage());
                }
            }
        } catch (IOException exception) {
            if (running.get() && connection != null && connection.username == null) {
                System.err.println("Chat client setup failed: " + exception.getMessage());
            }
        } finally {
            if (username != null && connection != null && clients.remove(username, connection)) {
                closeQuietly(connection);
                if (running.get()) {
                    broadcast(ChatProtocol.SYSTEM + username + " left the classroom");
                }
            } else {
                closeQuietly(connection);
                closeQuietly(socket);
            }
        }
    }

    private void broadcast(String line) {
        for (ClientConnection client : new ArrayList<>(clients.values())) {
            try {
                client.send(line);
            } catch (IOException exception) {
                disconnectFailedClient(client);
            }
        }
    }

    private void disconnectFailedClient(ClientConnection client) {
        String username = client.username;
        if (username != null && clients.remove(username, client)) {
            closeQuietly(client);
            if (running.get()) {
                broadcast(ChatProtocol.SYSTEM + username + " left the classroom");
            }
        }
    }

    /** Stops accepting connections, informs connected clients, and releases all resources. */
    public synchronized void stop() {
        if (!running.getAndSet(false)) {
            return;
        }

        broadcast(ChatProtocol.SYSTEM + "Server is shutting down");
        closeQuietly(serverSocket);
        for (ClientConnection client : new ArrayList<>(clients.values())) {
            closeQuietly(client);
        }
        clients.clear();

        shutdownExecutor(acceptExecutor);
        shutdownExecutor(clientExecutor);
        serverSocket = null;
        acceptExecutor = null;
        clientExecutor = null;
    }

    private static void shutdownExecutor(ExecutorService executor) {
        if (executor == null) {
            return;
        }
        executor.shutdownNow();
        try {
            executor.awaitTermination(2, TimeUnit.SECONDS);
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
        }
    }

    @Override
    public void close() {
        stop();
    }

    private static void closeQuietly(Closeable closeable) {
        if (closeable == null) {
            return;
        }
        try {
            closeable.close();
        } catch (IOException ignored) {
            // Best-effort cleanup after another network operation has already failed.
        }
    }

    public static void main(String[] args) {
        int port;
        try {
            port = args.length == 0 ? DEFAULT_PORT : Integer.parseInt(args[0]);
        } catch (NumberFormatException exception) {
            System.err.println("Usage: ChatServer [port]");
            return;
        }

        try (ChatServer server = new ChatServer(port)) {
            Runtime.getRuntime().addShutdownHook(new Thread(server::stop, "chat-shutdown"));
            server.start();
            System.out.println("ClassPulse chat server listening on TCP port " + server.getPort());
            Thread.currentThread().join();
        } catch (IOException exception) {
            System.err.println("Unable to start chat server: " + exception.getMessage());
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
        }
    }

    private static final class ClientConnection implements Closeable {
        private final Socket socket;
        private final BufferedReader reader;
        private final BufferedWriter writer;
        private String username;

        private ClientConnection(Socket socket) throws IOException {
            this.socket = socket;
            this.reader = new BufferedReader(
                    new InputStreamReader(socket.getInputStream(), StandardCharsets.UTF_8));
            this.writer = new BufferedWriter(
                    new OutputStreamWriter(socket.getOutputStream(), StandardCharsets.UTF_8));
        }

        private synchronized void send(String line) throws IOException {
            writer.write(line);
            writer.newLine();
            writer.flush();
        }

        @Override
        public void close() throws IOException {
            socket.close();
        }
    }
}
