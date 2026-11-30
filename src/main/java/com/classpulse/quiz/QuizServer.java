package com.classpulse.quiz;

import java.io.BufferedReader;
import java.io.BufferedWriter;
import java.io.Closeable;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.OutputStreamWriter;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.SocketException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.ThreadFactory;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Multithreaded TCP Quiz Server for ClassPulse.
 *
 * <p>Demonstrates concurrent network programming using {@link ServerSocket}, {@link Socket},
 * and an {@link ExecutorService} worker thread pool. Manages multiple concurrent participant
 * connections, thread-safe score tracking via atomic variables, and real-time leaderboard
 * broadcasts without cross-client interference.</p>
 */
public final class QuizServer implements AutoCloseable {

    public static final int DEFAULT_PORT = 5003;
    public static final int POINTS_PER_CORRECT_ANSWER = 10;

    private final int requestedPort;
    private final List<QuizQuestion> questions;
    private final ConcurrentHashMap<String, ClientConnection> clients = new ConcurrentHashMap<>();
    private final ConcurrentHashMap<String, AtomicInteger> scores = new ConcurrentHashMap<>();
    private final ConcurrentHashMap<String, AtomicInteger> correctCounts = new ConcurrentHashMap<>();
    private final ConcurrentHashMap<String, AtomicInteger> answeredCounts = new ConcurrentHashMap<>();
    private final ConcurrentHashMap<Integer, Set<String>> answeredQuestions = new ConcurrentHashMap<>();
    private final AtomicBoolean running = new AtomicBoolean();

    private volatile ServerSocket serverSocket;
    private volatile ExecutorService acceptExecutor;
    private volatile ExecutorService clientExecutor;

    public QuizServer() {
        this(DEFAULT_PORT, QuizBank.defaultQuestions());
    }

    public QuizServer(int port) {
        this(port, QuizBank.defaultQuestions());
    }

    public QuizServer(int port, List<QuizQuestion> questions) {
        if (port < 0 || port > 65_535) {
            throw new IllegalArgumentException("Port must be between 0 and 65535: " + port);
        }
        Objects.requireNonNull(questions, "Questions list cannot be null");
        if (questions.isEmpty()) {
            throw new IllegalArgumentException("Questions list cannot be empty");
        }
        this.requestedPort = port;
        this.questions = Collections.unmodifiableList(new ArrayList<>(questions));
    }

    /**
     * Starts listening for client connections on a dedicated thread pool and returns immediately.
     */
    public synchronized void start() throws IOException {
        if (running.get()) {
            throw new IllegalStateException("Quiz server is already running");
        }

        ServerSocket socket = new ServerSocket();
        ExecutorService newAcceptExecutor = null;
        ExecutorService newClientExecutor = null;

        try {
            socket.setReuseAddress(true);
            socket.bind(new InetSocketAddress("0.0.0.0", requestedPort));

            newAcceptExecutor = Executors.newSingleThreadExecutor(namedThreadFactory("quiz-accept"));
            newClientExecutor = Executors.newCachedThreadPool(namedThreadFactory("quiz-client"));

            this.serverSocket = socket;
            this.acceptExecutor = newAcceptExecutor;
            this.clientExecutor = newClientExecutor;
            this.running.set(true);

            this.acceptExecutor.execute(this::runAcceptLoop);
        } catch (Throwable t) {
            safeClose(socket);
            shutdownExecutor(newAcceptExecutor);
            shutdownExecutor(newClientExecutor);
            this.running.set(false);
            if (t instanceof IOException io) {
                throw io;
            }
            throw new IOException("Failed to start QuizServer", t);
        }
    }

    private void runAcceptLoop() {
        while (running.get()) {
            try {
                ServerSocket ss = this.serverSocket;
                if (ss == null || ss.isClosed()) {
                    break;
                }
                Socket clientSocket = ss.accept();
                clientSocket.setTcpNoDelay(true);

                ExecutorService pool = this.clientExecutor;
                if (pool != null && !pool.isShutdown()) {
                    pool.execute(() -> handleClientSocket(clientSocket));
                } else {
                    safeClose(clientSocket);
                }
            } catch (SocketException e) {
                // Triggered normally when server socket is closed during shutdown
                break;
            } catch (IOException e) {
                if (running.get()) {
                    System.err.println("[QuizServer] Error accepting client connection: " + e.getMessage());
                }
            }
        }
    }

    private void handleClientSocket(Socket socket) {
        ClientConnection connection = null;
        try {
            BufferedReader reader = new BufferedReader(new InputStreamReader(socket.getInputStream(), StandardCharsets.UTF_8));
            BufferedWriter writer = new BufferedWriter(new OutputStreamWriter(socket.getOutputStream(), StandardCharsets.UTF_8));

            String joinLine = QuizProtocol.readLine(reader);
            if (joinLine == null) {
                safeClose(socket);
                return;
            }

            if (!joinLine.startsWith(QuizProtocol.CMD_JOIN)) {
                writer.write(QuizProtocol.formatError("Expected JOIN<TAB>username command") + "\n");
                writer.flush();
                safeClose(socket);
                return;
            }

            String requestedName = joinLine.substring(QuizProtocol.CMD_JOIN.length()).trim();
            String validName;
            try {
                validName = QuizProtocol.validateUsername(requestedName);
            } catch (IllegalArgumentException ex) {
                writer.write(QuizProtocol.formatError(ex.getMessage()) + "\n");
                writer.flush();
                safeClose(socket);
                return;
            }

            connection = new ClientConnection(validName, socket, reader, writer);
            ClientConnection existing = clients.putIfAbsent(validName, connection);
            if (existing != null) {
                writer.write(QuizProtocol.formatError("Username already in use by an active participant") + "\n");
                writer.flush();
                safeClose(socket);
                return;
            }

            // Initialize thread-safe player state if not already present
            scores.putIfAbsent(validName, new AtomicInteger(0));
            correctCounts.putIfAbsent(validName, new AtomicInteger(0));
            answeredCounts.putIfAbsent(validName, new AtomicInteger(0));

            // Welcome participant
            connection.send(QuizProtocol.formatWelcome(validName, questions.size()));
            broadcastSystemMessage("Player '" + validName + "' joined the live quiz!");

            // Send initial leaderboard and the first question
            broadcastLeaderboard();
            sendQuestion(connection, 0);

            // Client message loop
            String line;
            while (running.get() && (line = QuizProtocol.readLine(reader)) != null) {
                if (line.equals(QuizProtocol.CMD_QUIT)) {
                    break;
                } else if (line.startsWith(QuizProtocol.CMD_ANSWER)) {
                    handleAnswerCommand(connection, line.substring(QuizProtocol.CMD_ANSWER.length()));
                } else {
                    connection.send(QuizProtocol.formatError("Unrecognized command: " + line));
                }
            }
        } catch (IOException ignored) {
            // Client disconnection or read error handled cleanly below
        } finally {
            if (connection != null) {
                disconnectClient(connection);
            } else {
                safeClose(socket);
            }
        }
    }

    private void handleAnswerCommand(ClientConnection connection, String payload) {
        String[] parts = payload.split("\t");
        if (parts.length != 2) {
            connection.send(QuizProtocol.formatError("Invalid ANSWER syntax. Expected: ANSWER<TAB>questionId<TAB>selectedOptionIndex"));
            return;
        }

        int questionId;
        int selectedOption;
        try {
            questionId = Integer.parseInt(parts[0].trim());
            selectedOption = Integer.parseInt(parts[1].trim());
        } catch (NumberFormatException e) {
            connection.send(QuizProtocol.formatError("Invalid question ID or option index format"));
            return;
        }

        if (questionId < 1 || questionId > questions.size()) {
            connection.send(QuizProtocol.formatError("Question ID out of range: " + questionId));
            return;
        }

        QuizQuestion question = questions.get(questionId - 1);
        if (selectedOption < 0 || selectedOption >= question.getOptions().size()) {
            connection.send(QuizProtocol.formatError("Selected option index out of range: " + selectedOption));
            return;
        }

        String username = connection.username;

        // Idempotent and thread-safe submission check:
        // Set.add returns false if the user already submitted an answer for this question
        Set<String> answeredSet = answeredQuestions.computeIfAbsent(questionId, k -> ConcurrentHashMap.newKeySet());
        boolean firstSubmission = answeredSet.add(username);

        if (!firstSubmission) {
            connection.send(QuizProtocol.formatError("Answer already recorded for question #" + questionId));
            return;
        }

        boolean isCorrect = question.isCorrect(selectedOption);

        int earnedPoints = isCorrect ? POINTS_PER_CORRECT_ANSWER : 0;
        AtomicInteger scoreCounter = scores.computeIfAbsent(username, k -> new AtomicInteger(0));
        int totalScore = scoreCounter.addAndGet(earnedPoints);

        if (isCorrect) {
            correctCounts.computeIfAbsent(username, k -> new AtomicInteger(0)).incrementAndGet();
        }
        int totalAnswered = answeredCounts.computeIfAbsent(username, k -> new AtomicInteger(0)).incrementAndGet();

        // Send individual result feedback to this client
        connection.send(QuizProtocol.formatResult(questionId, isCorrect, question.getCorrectOptionIndex(), earnedPoints, totalScore));

        // Real-time leaderboard broadcast to all connected participants
        broadcastLeaderboard();

        // Deliver next question or quiz completion summary
        if (totalAnswered < questions.size()) {
            sendQuestion(connection, totalAnswered);
        } else {
            int finalCorrect = correctCounts.getOrDefault(username, new AtomicInteger(0)).get();
            String summary = "Congratulations " + username + "! You completed the quiz with "
                    + totalScore + " points (" + finalCorrect + "/" + questions.size() + " correct).";
            connection.send(QuizProtocol.formatQuizOver(summary));
        }
    }

    private void sendQuestion(ClientConnection connection, int questionIndex) {
        if (questionIndex >= 0 && questionIndex < questions.size()) {
            QuizQuestion q = questions.get(questionIndex);
            connection.send(QuizProtocol.formatQuestion(q, questions.size()));
        }
    }

    private void disconnectClient(ClientConnection connection) {
        String username = connection.username;
        if (clients.remove(username, connection)) {
            connection.close();
            broadcastSystemMessage("Player '" + username + "' left the quiz.");
            broadcastLeaderboard();
        }
    }

    /**
     * Broadcasts a system status message to all active client connections.
     */
    public void broadcastSystemMessage(String message) {
        String formatted = QuizProtocol.formatSystem(message);
        broadcastLine(formatted);
    }

    /**
     * Computes the current thread-safe leaderboard snapshot and broadcasts it to all connected clients.
     */
    public void broadcastLeaderboard() {
        List<QuizLeaderboardEntry> leaderboard = getLeaderboard();
        String formatted = QuizProtocol.formatLeaderboard(leaderboard);
        broadcastLine(formatted);
    }

    private void broadcastLine(String line) {
        for (ClientConnection conn : clients.values()) {
            conn.send(line);
        }
    }

    /**
     * Returns an immutable snapshot list of the current leaderboard sorted by score descending.
     */
    public List<QuizLeaderboardEntry> getLeaderboard() {
        List<QuizLeaderboardEntry> list = new ArrayList<>();
        for (Map.Entry<String, AtomicInteger> entry : scores.entrySet()) {
            String user = entry.getKey();
            int score = entry.getValue().get();
            int correct = correctCounts.getOrDefault(user, new AtomicInteger(0)).get();
            int total = answeredCounts.getOrDefault(user, new AtomicInteger(0)).get();
            list.add(new QuizLeaderboardEntry(user, score, correct, total, clients.containsKey(user)));
        }
        Collections.sort(list);
        return Collections.unmodifiableList(list);
    }

    public int getPort() {
        ServerSocket socket = this.serverSocket;
        if (socket == null || !socket.isBound()) {
            return requestedPort;
        }
        return socket.getLocalPort();
    }

    public int getConnectedCount() {
        return clients.size();
    }

    public int getScore(String username) {
        AtomicInteger score = scores.get(username);
        return score == null ? 0 : score.get();
    }

    public List<QuizQuestion> getQuestions() {
        return questions;
    }

    public boolean isRunning() {
        return running.get();
    }

    @Override
    public synchronized void close() {
        if (!running.compareAndSet(true, false)) {
            return;
        }

        // Close server socket to interrupt the accept loop
        safeClose(serverSocket);
        serverSocket = null;

        // Disconnect all connected clients cleanly
        for (ClientConnection conn : clients.values()) {
            conn.send(QuizProtocol.formatSystem("Server is shutting down..."));
            conn.close();
        }
        clients.clear();

        // Shut down thread pools
        shutdownExecutor(acceptExecutor);
        shutdownExecutor(clientExecutor);
        acceptExecutor = null;
        clientExecutor = null;
    }

    private static void shutdownExecutor(ExecutorService executor) {
        if (executor != null && !executor.isShutdown()) {
            executor.shutdown();
            try {
                if (!executor.awaitTermination(2, TimeUnit.SECONDS)) {
                    executor.shutdownNow();
                }
            } catch (InterruptedException e) {
                executor.shutdownNow();
                Thread.currentThread().interrupt();
            }
        }
    }

    private static void safeClose(Closeable closeable) {
        if (closeable != null) {
            try {
                closeable.close();
            } catch (IOException ignored) {
            }
        }
    }

    private static ThreadFactory namedThreadFactory(String prefix) {
        AtomicInteger counter = new AtomicInteger(1);
        return r -> {
            Thread t = new Thread(r, prefix + "-" + counter.getAndIncrement());
            t.setDaemon(true);
            return t;
        };
    }

    /**
     * Encapsulates an active client connection with synchronized writing to prevent message interleaving.
     */
    private static final class ClientConnection implements Closeable {
        final String username;
        final Socket socket;
        final BufferedReader reader;
        final BufferedWriter writer;
        final AtomicBoolean closed = new AtomicBoolean(false);

        ClientConnection(String username, Socket socket, BufferedReader reader, BufferedWriter writer) {
            this.username = username;
            this.socket = socket;
            this.reader = reader;
            this.writer = writer;
        }

        synchronized void send(String line) {
            if (closed.get()) {
                return;
            }
            try {
                writer.write(line);
                writer.write("\n");
                writer.flush();
            } catch (IOException ignored) {
                close();
            }
        }

        @Override
        public void close() {
            if (closed.compareAndSet(false, true)) {
                safeClose(writer);
                safeClose(reader);
                safeClose(socket);
            }
        }
    }

    /**
     * Standalone CLI entry point to run the Quiz Server independently.
     */
    public static void main(String[] args) {
        int port = DEFAULT_PORT;
        if (args.length > 0) {
            try {
                port = Integer.parseInt(args[0]);
            } catch (NumberFormatException e) {
                System.err.println("Invalid port number: " + args[0]);
                System.exit(1);
                return;
            }
        }

        QuizServer server = new QuizServer(port);
        try {
            server.start();
            System.out.println("==================================================");
            System.out.println(" ClassPulse Multithreaded Quiz Server Started!");
            System.out.println(" Listening on TCP port: " + server.getPort());
            System.out.println(" Total Questions: " + server.getQuestions().size());
            System.out.println(" Press Ctrl+C to stop the server.");
            System.out.println("==================================================");

            Runtime.getRuntime().addShutdownHook(new Thread(() -> {
                System.out.println("\n[QuizServer] Shutting down server...");
                server.close();
            }));

            // Keep main thread alive
            while (server.isRunning()) {
                Thread.sleep(1000);
            }
        } catch (Exception e) {
            System.err.println("[QuizServer] Fatal error: " + e.getMessage());
            server.close();
        }
    }
}
