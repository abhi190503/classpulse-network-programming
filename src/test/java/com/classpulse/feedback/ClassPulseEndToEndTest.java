package com.classpulse.feedback;

import com.classpulse.chat.ChatClient;
import com.classpulse.chat.ChatServer;
import com.classpulse.quiz.QuizProtocol;
import com.classpulse.quiz.QuizQuestion;
import com.classpulse.quiz.QuizServer;
import com.classpulse.reactions.Participant;
import com.classpulse.reactions.ReactionClientManager;
import com.classpulse.reactions.ReactionConstants;
import com.classpulse.reactions.ReactionEventListener;
import com.classpulse.reactions.ReactionPacket;
import com.classpulse.resources.AvailabilityKind;
import com.classpulse.resources.ResourceAnalysisResult;
import com.classpulse.resources.ResourceAnalyzer;
import com.sun.net.httpserver.HttpServer;
import java.io.BufferedReader;
import java.io.BufferedWriter;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.OutputStreamWriter;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import javax.net.ssl.SSLContext;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.io.TempDir;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Final integration proof that every ClassPulse networking stack can operate at once. */
@Timeout(45)
class ClassPulseEndToEndTest {

    @TempDir
    Path certificateDirectory;

    @Test
    void allFiveModulesExchangeRealNetworkTrafficWithoutInterference() throws Exception {
        char[] password = UUID.randomUUID().toString().toCharArray();
        ChatServer chat = new ChatServer(0);
        QuizServer quiz = new QuizServer(0);
        ReactionClientManager reactionsA = null;
        ReactionClientManager reactionsB = null;
        SecureFeedbackServer feedback = null;
        HttpServer http = null;
        ExecutorService workers = Executors.newCachedThreadPool();
        Future<?> feedbackLoop = null;
        Exception feedbackShutdownFailure = null;
        List<ChatClient> chatClients = new ArrayList<>();
        List<QuizPeer> quizClients = new ArrayList<>();

        try {
            chat.start();
            quiz.start();

            InetAddress loopback = InetAddress.getByName("127.0.0.1");
            reactionsA = new ReactionClientManager("e2e-alice", "Alice", 0, loopback, 0, 250, 2_000);
            reactionsB = new ReactionClientManager("e2e-bob", "Bob", 0, loopback, 0, 250, 2_000);
            reactionsA.start();
            reactionsB.start();
            ReactionClientManager activeReactionsA = reactionsA;
            ReactionClientManager activeReactionsB = reactionsB;

            http = HttpServer.create(new InetSocketAddress(loopback, 0), 0);
            http.createContext("/lesson", exchange -> {
                byte[] body = "ClassPulse lesson".getBytes(StandardCharsets.UTF_8);
                if ("HEAD".equals(exchange.getRequestMethod())) {
                    exchange.sendResponseHeaders(200, -1);
                } else {
                    exchange.sendResponseHeaders(200, body.length);
                    exchange.getResponseBody().write(body);
                }
                exchange.close();
            });
            http.setExecutor(workers);
            http.start();

            Path identity = TlsTestMaterial.generateServerKeyStore(
                    certificateDirectory, password, "cp07-e2e", false, true);
            Path trustStore = TlsTestMaterial.exportCaTrustStore(
                    certificateDirectory, identity, "cp07-e2e", password);
            SSLContext serverContext = SecureFeedbackServer.createSslContext(identity, password);
            SSLContext clientContext = SecureFeedbackClient.createSslContext(trustStore, password);
            feedback = new SecureFeedbackServer(serverContext, 0);
            SecureFeedbackServer activeFeedback = feedback;
            feedbackLoop = workers.submit(() -> {
                activeFeedback.serve();
                return null;
            });

            ChatProbe aliceProbe = new ChatProbe("Bob", "Quiz and reactions are live");
            ChatProbe bobProbe = new ChatProbe("Alice", "All modules are online");
            ChatProbe carolProbe = new ChatProbe("Alice", "All modules are online");
            ChatClient alice = connectChat(chat, "Alice", aliceProbe, chatClients);
            ChatClient bob = connectChat(chat, "Bob", bobProbe, chatClients);
            connectChat(chat, "Carol", carolProbe, chatClients);
            awaitCondition(() -> chat.getConnectedClientCount() == 3, "three chat clients to register");

            CountDownLatch reactionReceived = new CountDownLatch(1);
            String reaction = ReactionConstants.SUPPORTED_EMOJIS[0];
            reactionsB.addListener(new ReactionListener() {
                @Override
                public void onReactionReceived(ReactionPacket packet, InetSocketAddress sender) {
                    if ("e2e-alice".equals(packet.getSenderId()) && reaction.equals(packet.getPayload())) {
                        reactionReceived.countDown();
                    }
                }
            });
            reactionsA.addDirectPeer(new InetSocketAddress(loopback, reactionsB.getBoundPort()));
            awaitCondition(() -> activeReactionsA.getActiveParticipants().containsKey("e2e-bob")
                    && activeReactionsB.getActiveParticipants().containsKey("e2e-alice"),
                    "both UDP participants to discover each other");

            for (String name : List.of("QuizAlice", "QuizBob", "QuizCarol")) {
                QuizPeer peer = new QuizPeer(quiz.getPort(), name);
                peer.joinAndAwaitQuestion();
                quizClients.add(peer);
            }

            alice.sendMessage("All modules are online");
            bob.sendMessage("Quiz and reactions are live");
            reactionsA.sendReaction(reaction);

            CountDownLatch answersReady = new CountDownLatch(quizClients.size());
            CountDownLatch answerStart = new CountDownLatch(1);
            List<Future<?>> answerTasks = new ArrayList<>();
            QuizQuestion firstQuestion = quiz.getQuestions().getFirst();
            for (QuizPeer peer : quizClients) {
                answerTasks.add(workers.submit(() -> {
                    answersReady.countDown();
                    assertTrue(answerStart.await(5, TimeUnit.SECONDS));
                    peer.answer(firstQuestion.getId(), firstQuestion.getCorrectOptionIndex());
                    return null;
                }));
            }
            assertTrue(answersReady.await(5, TimeUnit.SECONDS));
            answerStart.countDown();
            for (Future<?> task : answerTasks) {
                task.get(5, TimeUnit.SECONDS);
            }

            ResourceAnalysisResult resource = new ResourceAnalyzer().analyze(
                    "http://localhost:" + http.getAddress().getPort() + "/lesson?module=e2e#result");
            SecureFeedbackClient.FeedbackResult secureResult = new SecureFeedbackClient(
                    clientContext, "localhost", feedback.getPort()).sendFeedback("All five modules verified together");

            assertTrue(bobProbe.received.await(5, TimeUnit.SECONDS));
            assertTrue(carolProbe.received.await(5, TimeUnit.SECONDS));
            assertTrue(aliceProbe.received.await(5, TimeUnit.SECONDS));
            assertTrue(reactionReceived.await(5, TimeUnit.SECONDS));
            for (QuizPeer peer : quizClients) {
                assertTrue(peer.readUntil("RESULT\t" + firstQuestion.getId() + "\t").contains("CORRECT"));
                assertEquals(QuizServer.POINTS_PER_CORRECT_ANSWER, quiz.getScore(peer.username));
            }
            assertTrue(resource.isValidUrl());
            assertNotNull(resource.dnsResolution());
            assertEquals(AvailabilityKind.SUCCESS, resource.availability().kind());
            assertEquals("OK: Feedback received securely.", secureResult.response());
            assertTrue(secureResult.protocol().startsWith("TLS"));
            assertFalse(secureResult.cipherSuite().contains("NULL"));

            assertTrue(chat.isRunning());
            assertTrue(quiz.isRunning());
            assertTrue(reactionsA.isActive());
            assertTrue(reactionsB.isActive());
        } finally {
            for (QuizPeer client : quizClients) {
                try {
                    client.close();
                } catch (IOException ignored) {
                    // Continue closing every remaining test resource.
                }
            }
            for (ChatClient client : chatClients) {
                client.close();
            }
            if (reactionsB != null) {
                reactionsB.stop();
            }
            if (reactionsA != null) {
                reactionsA.stop();
            }
            if (http != null) {
                http.stop(0);
            }
            if (feedback != null) {
                feedback.close();
            }
            if (feedbackLoop != null) {
                try {
                    feedbackLoop.get(5, TimeUnit.SECONDS);
                } catch (Exception failure) {
                    feedbackShutdownFailure = failure;
                }
            }
            quiz.close();
            chat.close();
            workers.shutdownNow();
            assertTrue(workers.awaitTermination(5, TimeUnit.SECONDS));
            Arrays.fill(password, '\0');
            if (feedbackShutdownFailure != null) {
                throw feedbackShutdownFailure;
            }
        }
    }

    private static ChatClient connectChat(ChatServer server, String username, ChatProbe probe,
                                          List<ChatClient> clients) throws IOException {
        ChatClient client = new ChatClient(probe);
        client.connect("127.0.0.1", server.getPort(), username, 5_000);
        clients.add(client);
        return client;
    }

    private static void awaitCondition(Condition condition, String description) throws Exception {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
        while (!condition.evaluate() && System.nanoTime() < deadline) {
            Thread.sleep(10);
        }
        assertTrue(condition.evaluate(), "Timed out waiting for " + description);
    }

    @FunctionalInterface
    private interface Condition {
        boolean evaluate() throws Exception;
    }

    private static final class ChatProbe implements ChatClient.Listener {
        private final String expectedSender;
        private final String expectedMessage;
        private final CountDownLatch received = new CountDownLatch(1);

        private ChatProbe(String expectedSender, String expectedMessage) {
            this.expectedSender = expectedSender;
            this.expectedMessage = expectedMessage;
        }

        @Override
        public void onMessage(String username, String message) {
            if (expectedSender.equals(username) && expectedMessage.equals(message)) {
                received.countDown();
            }
        }
    }

    private abstract static class ReactionListener implements ReactionEventListener {
        @Override public void onParticipantJoined(Participant participant) { }
        @Override public void onParticipantUpdated(Participant participant) { }
        @Override public void onParticipantLeft(Participant participant, String reason) { }
        @Override public void onStatusMessage(String message) { }
        @Override public void onError(String errorMessage, Throwable cause) { }
    }

    private static final class QuizPeer implements AutoCloseable {
        private final String username;
        private final Socket socket;
        private final BufferedReader reader;
        private final BufferedWriter writer;

        private QuizPeer(int port, String username) throws IOException {
            this.username = username;
            socket = new Socket();
            socket.connect(new InetSocketAddress("127.0.0.1", port), 5_000);
            socket.setSoTimeout(5_000);
            reader = new BufferedReader(new InputStreamReader(socket.getInputStream(), StandardCharsets.UTF_8));
            writer = new BufferedWriter(new OutputStreamWriter(socket.getOutputStream(), StandardCharsets.UTF_8));
        }

        private void joinAndAwaitQuestion() throws IOException {
            send("JOIN\t" + username);
            assertTrue(readUntil("WELCOME\t" + username).startsWith("WELCOME\t" + username));
            assertTrue(readUntil("QUESTION\t1\t").startsWith("QUESTION\t1\t"));
        }

        private void answer(int questionId, int option) throws IOException {
            send("ANSWER\t" + questionId + "\t" + option);
        }

        private String readUntil(String prefix) throws IOException {
            String line;
            while ((line = QuizProtocol.readLine(reader)) != null) {
                if (line.startsWith(prefix)) {
                    return line;
                }
            }
            throw new IOException("Quiz server closed before sending " + prefix);
        }

        private void send(String line) throws IOException {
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
