package com.classpulse.quiz;

import java.io.BufferedReader;
import java.io.BufferedWriter;
import java.io.Closeable;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.OutputStreamWriter;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Socket client for the ClassPulse Multithreaded Quiz.
 *
 * <p>Handles connecting to {@link QuizServer}, background message listening,
 * sending answers and quit commands, and notifying a registered {@link QuizEventListener}.</p>
 */
public final class QuizClient implements AutoCloseable {

    public static final String DEFAULT_HOST = "localhost";
    public static final int DEFAULT_PORT = QuizServer.DEFAULT_PORT;
    private static final int CONNECT_TIMEOUT_MS = 5000;

    private final String host;
    private final int port;
    private final String username;
    private final QuizEventListener listener;
    private final AtomicBoolean connected = new AtomicBoolean(false);

    private volatile Socket socket;
    private volatile BufferedReader reader;
    private volatile BufferedWriter writer;
    private volatile Thread listenerThread;

    public QuizClient(String host, int port, String username, QuizEventListener listener) {
        this.host = Objects.requireNonNull(host, "Host cannot be null").trim();
        if (this.host.isEmpty()) {
            throw new IllegalArgumentException("Host cannot be blank");
        }
        if (port <= 0 || port > 65_535) {
            throw new IllegalArgumentException("Port must be between 1 and 65535: " + port);
        }
        this.port = port;
        this.username = QuizProtocol.validateUsername(username);
        this.listener = Objects.requireNonNull(listener, "Listener cannot be null");
    }

    /**
     * Connects to the server, sends the JOIN command, and starts the background listener thread.
     */
    public synchronized void connect() throws IOException {
        if (connected.get()) {
            throw new IllegalStateException("Quiz client is already connected");
        }

        Socket s = new Socket();
        try {
            s.connect(new InetSocketAddress(host, port), CONNECT_TIMEOUT_MS);
            s.setTcpNoDelay(true);

            BufferedReader r = new BufferedReader(new InputStreamReader(s.getInputStream(), StandardCharsets.UTF_8));
            BufferedWriter w = new BufferedWriter(new OutputStreamWriter(s.getOutputStream(), StandardCharsets.UTF_8));

            // Send JOIN command
            w.write(QuizProtocol.formatJoin(username));
            w.write("\n");
            w.flush();

            this.socket = s;
            this.reader = r;
            this.writer = w;
            this.connected.set(true);

            Thread t = new Thread(this::runReceiveLoop, "quiz-client-" + username);
            t.setDaemon(true);
            this.listenerThread = t;
            t.start();

            listener.onConnected(host, port);
        } catch (Throwable t) {
            safeClose(s);
            this.connected.set(false);
            if (t instanceof IOException io) {
                throw io;
            }
            throw new IOException("Failed to connect to QuizServer at " + host + ":" + port, t);
        }
    }

    private void runReceiveLoop() {
        String disconnectReason = "Connection closed";
        try {
            String line;
            while (connected.get() && (line = QuizProtocol.readLine(reader)) != null) {
                dispatchServerMessage(line);
            }
        } catch (IOException e) {
            disconnectReason = "I/O Error: " + e.getMessage();
        } finally {
            closeInternal(disconnectReason);
        }
    }

    private void dispatchServerMessage(String line) {
        if (line.startsWith(QuizProtocol.MSG_QUESTION)) {
            handleQuestionMessage(line.substring(QuizProtocol.MSG_QUESTION.length()));
        } else if (line.startsWith(QuizProtocol.MSG_RESULT)) {
            handleResultMessage(line.substring(QuizProtocol.MSG_RESULT.length()));
        } else if (line.startsWith(QuizProtocol.MSG_LEADERBOARD)) {
            handleLeaderboardMessage(line.substring(QuizProtocol.MSG_LEADERBOARD.length()));
        } else if (line.startsWith(QuizProtocol.MSG_WELCOME)) {
            handleWelcomeMessage(line.substring(QuizProtocol.MSG_WELCOME.length()));
        } else if (line.startsWith(QuizProtocol.MSG_QUIZ_OVER)) {
            String summary = line.substring(QuizProtocol.MSG_QUIZ_OVER.length());
            listener.onQuizOver(summary);
        } else if (line.startsWith(QuizProtocol.MSG_SYSTEM)) {
            String sysMsg = line.substring(QuizProtocol.MSG_SYSTEM.length());
            listener.onSystemMessage(sysMsg);
        } else if (line.startsWith(QuizProtocol.MSG_ERROR)) {
            String errorMsg = line.substring(QuizProtocol.MSG_ERROR.length());
            listener.onError(errorMsg);
        }
    }

    private void handleWelcomeMessage(String payload) {
        String[] parts = payload.split("\t");
        String name = parts.length > 0 ? parts[0] : username;
        int total = parts.length > 1 ? parseIntSafely(parts[1], 0) : 0;
        listener.onWelcome(name, total);
    }

    private void handleQuestionMessage(String payload) {
        String[] parts = payload.split("\t");
        if (parts.length >= 4) {
            int qId = parseIntSafely(parts[0], 1);
            int total = parseIntSafely(parts[1], 1);
            String questionText = parts[2];
            List<String> options = new ArrayList<>();
            for (int i = 3; i < parts.length; i++) {
                options.add(parts[i]);
            }
            QuizQuestion question = new QuizQuestion(qId, questionText, options, 0, "");
            listener.onQuestion(question, total);
        }
    }

    private void handleResultMessage(String payload) {
        String[] parts = payload.split("\t");
        if (parts.length >= 5) {
            int qId = parseIntSafely(parts[0], 1);
            boolean correct = "CORRECT".equalsIgnoreCase(parts[1]);
            int correctOption = parseIntSafely(parts[2], 0);
            int earnedPoints = parseIntSafely(parts[3], 0);
            int totalScore = parseIntSafely(parts[4], 0);
            listener.onResult(qId, correct, correctOption, earnedPoints, totalScore);
        }
    }

    private void handleLeaderboardMessage(String payload) {
        List<QuizLeaderboardEntry> list = QuizProtocol.parseLeaderboard(payload);
        listener.onLeaderboard(list);
    }

    /**
     * Submits an answer for the given question ID and selected option index.
     */
    public synchronized void sendAnswer(int questionId, int selectedOptionIndex) throws IOException {
        checkConnected();
        String line = QuizProtocol.formatAnswer(questionId, selectedOptionIndex);
        writer.write(line);
        writer.write("\n");
        writer.flush();
    }

    /**
     * Gracefully notifies the server that this client is leaving and closes the socket.
     */
    public synchronized void sendQuit() {
        if (!connected.get()) {
            return;
        }
        try {
            if (writer != null) {
                writer.write(QuizProtocol.formatQuit());
                writer.write("\n");
                writer.flush();
            }
        } catch (IOException ignored) {
        } finally {
            close();
        }
    }

    private void checkConnected() throws IOException {
        if (!connected.get() || socket == null || socket.isClosed()) {
            throw new IOException("Quiz client is not connected to server");
        }
    }

    private void closeInternal(String reason) {
        if (connected.compareAndSet(true, false)) {
            safeClose(writer);
            safeClose(reader);
            safeClose(socket);
            writer = null;
            reader = null;
            socket = null;
            listener.onDisconnected(reason);
        }
    }

    @Override
    public synchronized void close() {
        closeInternal("Client requested disconnect");
    }

    public boolean isConnected() {
        return connected.get() && socket != null && socket.isConnected() && !socket.isClosed();
    }

    public String getUsername() {
        return username;
    }

    public String getHost() {
        return host;
    }

    public int getPort() {
        return port;
    }

    private static int parseIntSafely(String s, int fallback) {
        try {
            return Integer.parseInt(s.trim());
        } catch (Exception e) {
            return fallback;
        }
    }

    private static void safeClose(Closeable c) {
        if (c != null) {
            try {
                c.close();
            } catch (IOException ignored) {
            }
        }
    }
}
