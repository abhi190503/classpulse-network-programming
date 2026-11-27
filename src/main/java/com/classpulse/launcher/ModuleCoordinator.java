package com.classpulse.launcher;

import com.classpulse.chat.ChatServer;
import com.classpulse.feedback.SecureFeedbackServer;
import com.classpulse.quiz.QuizServer;
import java.io.IOException;
import java.nio.file.Path;
import java.security.GeneralSecurityException;
import java.util.Arrays;
import java.util.Objects;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.BiConsumer;
import javax.net.ssl.SSLContext;

/** Owns only servers explicitly started by the shared launcher. */
public final class ModuleCoordinator implements AutoCloseable {
    private final int chatPort;
    private final int quizPort;
    private final int feedbackPort;
    private final ExecutorService executor = Executors.newCachedThreadPool(
            Thread.ofPlatform().name("classpulse-launcher-", 0).daemon(true).factory());
    private volatile ChatServer chatServer;
    private volatile QuizServer quizServer;
    private volatile SecureFeedbackServer feedbackServer;
    private volatile BiConsumer<ModuleDefinition, Throwable> failureHandler = (module, failure) -> { };

    public ModuleCoordinator() {
        this(ChatServer.DEFAULT_PORT, QuizServer.DEFAULT_PORT, SecureFeedbackServer.DEFAULT_PORT);
    }

    ModuleCoordinator(int chatPort, int quizPort, int feedbackPort) {
        this.chatPort = validatePort(chatPort);
        this.quizPort = validatePort(quizPort);
        this.feedbackPort = validatePort(feedbackPort);
    }

    public void setFailureHandler(BiConsumer<ModuleDefinition, Throwable> handler) {
        failureHandler = Objects.requireNonNull(handler, "A failure handler is required");
    }

    public CompletableFuture<Integer> startChatServer() {
        return CompletableFuture.supplyAsync(() -> {
            synchronized (this) {
                if (chatServer != null && chatServer.isRunning()) {
                    return chatServer.getPort();
                }
                ChatServer server = new ChatServer(chatPort);
                try {
                    server.start();
                } catch (IOException failure) {
                    throw new ServerStartupException("TCP chat server could not bind to port " + chatPort, failure);
                }
                chatServer = server;
                return server.getPort();
            }
        }, executor);
    }

    public CompletableFuture<Void> stopChatServer() {
        return CompletableFuture.runAsync(() -> {
            ChatServer server;
            synchronized (this) {
                server = chatServer;
                chatServer = null;
            }
            if (server != null) {
                server.close();
            }
        }, executor);
    }

    public CompletableFuture<Integer> startQuizServer() {
        return CompletableFuture.supplyAsync(() -> {
            synchronized (this) {
                if (quizServer != null && quizServer.isRunning()) {
                    return quizServer.getPort();
                }
                QuizServer server = new QuizServer(quizPort);
                try {
                    server.start();
                } catch (IOException failure) {
                    throw new ServerStartupException("Quiz server could not bind to port " + quizPort, failure);
                }
                quizServer = server;
                return server.getPort();
            }
        }, executor);
    }

    public CompletableFuture<Void> stopQuizServer() {
        return CompletableFuture.runAsync(() -> {
            QuizServer server;
            synchronized (this) {
                server = quizServer;
                quizServer = null;
            }
            if (server != null) {
                server.close();
            }
        }, executor);
    }

    public CompletableFuture<Integer> startFeedbackServer() {
        return CompletableFuture.supplyAsync(() -> {
            synchronized (this) {
                if (feedbackServer != null) {
                    return feedbackServer.getPort();
                }
                SecureFeedbackServer server = createFeedbackServer();
                feedbackServer = server;
                executor.execute(() -> serveFeedback(server));
                return server.getPort();
            }
        }, executor);
    }

    private SecureFeedbackServer createFeedbackServer() {
        String keyStorePath = System.getenv("CLASSPULSE_TLS_KEYSTORE");
        String passwordValue = System.getenv("CLASSPULSE_TLS_KEYSTORE_PASSWORD");
        if (keyStorePath == null || keyStorePath.isBlank()
                || passwordValue == null || passwordValue.isEmpty()) {
            throw new ServerStartupException("Set CLASSPULSE_TLS_KEYSTORE and "
                    + "CLASSPULSE_TLS_KEYSTORE_PASSWORD before starting the TLS server");
        }
        char[] password = passwordValue.toCharArray();
        try {
            SSLContext context = SecureFeedbackServer.createSslContext(Path.of(keyStorePath), password);
            return new SecureFeedbackServer(context, feedbackPort);
        } catch (IOException | GeneralSecurityException | IllegalArgumentException failure) {
            throw new ServerStartupException("TLS feedback server could not start on port " + feedbackPort, failure);
        } finally {
            Arrays.fill(password, '\0');
        }
    }

    private void serveFeedback(SecureFeedbackServer server) {
        try {
            server.serve();
        } catch (IOException failure) {
            synchronized (this) {
                if (feedbackServer == server) {
                    feedbackServer = null;
                    failureHandler.accept(ModuleDefinition.FEEDBACK, failure);
                }
            }
        }
    }

    public CompletableFuture<Void> stopFeedbackServer() {
        return CompletableFuture.runAsync(() -> {
            SecureFeedbackServer server;
            synchronized (this) {
                server = feedbackServer;
                feedbackServer = null;
            }
            if (server != null) {
                try {
                    server.close();
                } catch (IOException failure) {
                    throw new ServerStartupException("TLS feedback server did not close cleanly", failure);
                }
            }
        }, executor);
    }

    public CompletableFuture<Void> closeAsync() {
        return CompletableFuture.runAsync(this::close, executor);
    }

    @Override
    public void close() {
        ChatServer chat;
        QuizServer quiz;
        SecureFeedbackServer feedback;
        synchronized (this) {
            chat = chatServer;
            quiz = quizServer;
            feedback = feedbackServer;
            chatServer = null;
            quizServer = null;
            feedbackServer = null;
        }
        if (chat != null) {
            chat.close();
        }
        if (quiz != null) {
            quiz.close();
        }
        if (feedback != null) {
            try {
                feedback.close();
            } catch (IOException failure) {
                failureHandler.accept(ModuleDefinition.FEEDBACK, failure);
            }
        }
        executor.shutdown();
    }

    private static int validatePort(int port) {
        if (port < 0 || port > 65_535) {
            throw new IllegalArgumentException("Port must be between 0 and 65535");
        }
        return port;
    }

    public static final class ServerStartupException extends RuntimeException {
        ServerStartupException(String message) {
            super(message);
        }

        ServerStartupException(String message, Throwable cause) {
            super(message, cause);
        }
    }
}
