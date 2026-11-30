package com.classpulse.quiz;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import java.io.BufferedReader;
import java.io.BufferedWriter;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.OutputStreamWriter;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;

@Timeout(20)
class QuizServerTest {

    private QuizServer server;
    private int port;

    @BeforeEach
    void setUp() throws IOException {
        // Port 0 allocates an OS ephemeral port to avoid test port collisions
        server = new QuizServer(0);
        server.start();
        port = server.getPort();
        assertTrue(port > 0, "Server port should be assigned by the operating system");
        assertTrue(server.isRunning(), "Server should be running");
    }

    @AfterEach
    void tearDown() {
        if (server != null) {
            server.close();
        }
    }

    private static final class TestClientSocket implements AutoCloseable {
        final Socket socket;
        final BufferedReader in;
        final BufferedWriter out;

        TestClientSocket(int port) throws IOException {
            this.socket = new Socket("localhost", port);
            this.socket.setSoTimeout(5000);
            this.in = new BufferedReader(new InputStreamReader(socket.getInputStream(), StandardCharsets.UTF_8));
            this.out = new BufferedWriter(new OutputStreamWriter(socket.getOutputStream(), StandardCharsets.UTF_8));
        }

        void sendLine(String line) throws IOException {
            out.write(line);
            out.write("\n");
            out.flush();
        }

        String readLine() throws IOException {
            return QuizProtocol.readLine(in);
        }

        @Override
        public void close() throws IOException {
            socket.close();
        }
    }

    @Test
    void testServerStartupAndPortBinding() {
        assertEquals(0, server.getConnectedCount());
        assertFalse(server.getQuestions().isEmpty());
    }

    @Test
    void testAtLeastThreeClientsConcurrentConnection() throws Exception {
        try (TestClientSocket c1 = new TestClientSocket(port);
             TestClientSocket c2 = new TestClientSocket(port);
             TestClientSocket c3 = new TestClientSocket(port)) {

            // Join three clients concurrently
            c1.sendLine("JOIN\tAlice");
            c2.sendLine("JOIN\tBob");
            c3.sendLine("JOIN\tCharlie");

            // Read welcome messages
            String c1Welcome = c1.readLine();
            assertNotNull(c1Welcome);
            assertTrue(c1Welcome.startsWith("WELCOME\tAlice"));

            String c2Welcome = c2.readLine();
            assertNotNull(c2Welcome);
            assertTrue(c2Welcome.startsWith("WELCOME\tBob"));

            String c3Welcome = c3.readLine();
            assertNotNull(c3Welcome);
            assertTrue(c3Welcome.startsWith("WELCOME\tCharlie"));

            // Verify server tracks all three clients
            // Wait slightly for registrations to settle in map
            long deadline = System.currentTimeMillis() + 3000;
            while (server.getConnectedCount() < 3 && System.currentTimeMillis() < deadline) {
                Thread.sleep(50);
            }
            assertEquals(3, server.getConnectedCount(), "Server should register all three concurrent participants");
        }
    }

    @Test
    void testSimultaneousAnswerSubmissionAndThreadSafeScoring() throws Exception {
        int clientCount = 5;
        List<TestClientSocket> clients = new ArrayList<>();
        try {
            for (int i = 1; i <= clientCount; i++) {
                TestClientSocket client = new TestClientSocket(port);
                client.sendLine("JOIN\tPlayer" + i);
                // Drain welcome, system, leaderboard, and question 1
                drainUntilQuestion(client, 1);
                clients.add(client);
            }

            // Verify all 5 clients connected
            long deadline = System.currentTimeMillis() + 3000;
            while (server.getConnectedCount() < clientCount && System.currentTimeMillis() < deadline) {
                Thread.sleep(50);
            }
            assertEquals(clientCount, server.getConnectedCount());

            // Submit answers SIMULTANEOUSLY across multiple threads using CountDownLatch
            CountDownLatch readyLatch = new CountDownLatch(clientCount);
            CountDownLatch startLatch = new CountDownLatch(1);
            CountDownLatch doneLatch = new CountDownLatch(clientCount);

            ExecutorService pool = Executors.newFixedThreadPool(clientCount);
            AtomicInteger correctCount = new AtomicInteger(0);

            QuizQuestion q1 = server.getQuestions().get(0);
            int correctIndex = q1.getCorrectOptionIndex();

            for (int i = 0; i < clientCount; i++) {
                final int index = i;
                final TestClientSocket client = clients.get(i);
                // Even indexed players answer correctly, odd indexed answer incorrectly
                final int chosenOption = (index % 2 == 0) ? correctIndex : (correctIndex + 1) % q1.getOptions().size();
                if (chosenOption == correctIndex) {
                    correctCount.incrementAndGet();
                }

                pool.execute(() -> {
                    try {
                        readyLatch.countDown();
                        startLatch.await(); // Wait for simultaneous firing

                        client.sendLine("ANSWER\t1\t" + chosenOption);
                    } catch (Exception e) {
                        e.printStackTrace();
                    } finally {
                        doneLatch.countDown();
                    }
                });
            }

            readyLatch.await(5, TimeUnit.SECONDS);
            startLatch.countDown(); // Fire simultaneously
            doneLatch.await(5, TimeUnit.SECONDS);
            pool.shutdown();

            // Wait for answers to process and verify each client receives their RESULT
            for (int i = 0; i < clientCount; i++) {
                TestClientSocket client = clients.get(i);
                String resultLine = drainUntilResult(client, 1);
                assertNotNull(resultLine, "Client should receive result for question 1");
                assertTrue(resultLine.startsWith("RESULT\t1\t"));
                if (i % 2 == 0) {
                    assertTrue(resultLine.contains("CORRECT"), "Player should have CORRECT result: " + resultLine);
                } else {
                    assertTrue(resultLine.contains("INCORRECT"), "Player should have INCORRECT result: " + resultLine);
                }
            }

            // Verify thread-safe score tracking on the server
            for (int i = 0; i < clientCount; i++) {
                String username = "Player" + (i + 1);
                int expectedScore = (i % 2 == 0) ? QuizServer.POINTS_PER_CORRECT_ANSWER : 0;
                assertEquals(expectedScore, server.getScore(username), "Thread-safe score mismatch for " + username);
            }

            // Verify leaderboard snapshot integrity
            List<QuizLeaderboardEntry> leaderboard = server.getLeaderboard();
            assertEquals(clientCount, leaderboard.size());

        } finally {
            for (TestClientSocket c : clients) {
                try {
                    c.close();
                } catch (Exception ignored) {
                }
            }
        }
    }

    @Test
    void testDisconnectionResilience() throws Exception {
        try (TestClientSocket clientA = new TestClientSocket(port);
             TestClientSocket clientB = new TestClientSocket(port);
             TestClientSocket clientC = new TestClientSocket(port)) {

            clientA.sendLine("JOIN\tClientA");
            clientB.sendLine("JOIN\tClientB");
            clientC.sendLine("JOIN\tClientC");

            drainUntilQuestion(clientA, 1);
            drainUntilQuestion(clientB, 1);
            drainUntilQuestion(clientC, 1);

            // Abruptly terminate clientB
            clientB.close();

            // Allow disconnection to register on server
            long deadline = System.currentTimeMillis() + 3000;
            while (server.getConnectedCount() > 2 && System.currentTimeMillis() < deadline) {
                Thread.sleep(50);
            }

            QuizLeaderboardEntry departed = server.getLeaderboard().stream()
                    .filter(entry -> "ClientB".equals(entry.getUsername()))
                    .findFirst()
                    .orElseThrow();
            assertFalse(departed.isConnected(),
                    "Session score history should remain but a departed participant must be marked left");

            // ClientA and ClientC must continue completely unimpeded
            QuizQuestion q1 = server.getQuestions().get(0);
            clientA.sendLine("ANSWER\t1\t" + q1.getCorrectOptionIndex());
            clientC.sendLine("ANSWER\t1\t" + q1.getCorrectOptionIndex());

            String resA = drainUntilResult(clientA, 1);
            assertNotNull(resA, "ClientA should receive result even after ClientB disconnects");
            assertTrue(resA.contains("CORRECT"));

            String resC = drainUntilResult(clientC, 1);
            assertNotNull(resC, "ClientC should receive result even after ClientB disconnects");
            assertTrue(resC.contains("CORRECT"));

            assertEquals(QuizServer.POINTS_PER_CORRECT_ANSWER, server.getScore("ClientA"));
            assertEquals(QuizServer.POINTS_PER_CORRECT_ANSWER, server.getScore("ClientC"));
        }
    }

    @Test
    void testDuplicateAnswerIdempotency() throws Exception {
        try (TestClientSocket client = new TestClientSocket(port)) {
            client.sendLine("JOIN\tSoloPlayer");
            drainUntilQuestion(client, 1);

            QuizQuestion q1 = server.getQuestions().get(0);
            client.sendLine("ANSWER\t1\t" + q1.getCorrectOptionIndex());
            String res1 = drainUntilResult(client, 1);
            assertTrue(res1.contains("CORRECT"));

            // Immediately send answer for question 1 again
            client.sendLine("ANSWER\t1\t" + q1.getCorrectOptionIndex());
            String line2 = client.readLine();
            // Could receive leaderboard first or error
            boolean receivedError = false;
            for (int k = 0; k < 5; k++) {
                if (line2 != null && line2.startsWith("ERROR\tAnswer already recorded")) {
                    receivedError = true;
                    break;
                }
                line2 = client.readLine();
            }
            assertTrue(receivedError, "Second answer submission must return an ERROR rejection");
            assertEquals(QuizServer.POINTS_PER_CORRECT_ANSWER, server.getScore("SoloPlayer"),
                    "Score must NOT be incremented twice for the same question");
        }
    }

    @Test
    void testInvalidOptionDoesNotConsumeAnswer() throws Exception {
        try (TestClientSocket client = new TestClientSocket(port)) {
            client.sendLine("JOIN\tCarefulPlayer");
            drainUntilQuestion(client, 1);

            QuizQuestion question = server.getQuestions().get(0);
            client.sendLine("ANSWER\t1\t" + question.getOptions().size());

            String error = client.readLine();
            assertNotNull(error);
            assertTrue(error.startsWith("ERROR\tSelected option index out of range"));

            client.sendLine("ANSWER\t1\t" + question.getCorrectOptionIndex());
            String result = drainUntilResult(client, 1);
            assertNotNull(result);
            assertTrue(result.contains("CORRECT"));
            assertEquals(QuizServer.POINTS_PER_CORRECT_ANSWER, server.getScore("CarefulPlayer"));
        }
    }

    @Test
    void testDuplicateUsernameRejection() throws Exception {
        try (TestClientSocket c1 = new TestClientSocket(port);
             TestClientSocket c2 = new TestClientSocket(port)) {

            c1.sendLine("JOIN\tSameName");
            String welcome1 = c1.readLine();
            assertNotNull(welcome1);
            assertTrue(welcome1.startsWith("WELCOME\tSameName"));

            // Second client tries to join with identical username
            c2.sendLine("JOIN\tSameName");
            String line = c2.readLine();
            assertNotNull(line);
            assertTrue(line.startsWith("ERROR\t"), "Duplicate username should return ERROR");
            assertTrue(line.contains("Username already in use"));
        }
    }

    private static void drainUntilQuestion(TestClientSocket client, int questionId) throws IOException {
        String expectedPrefix = "QUESTION\t" + questionId + "\t";
        while (true) {
            String line = client.readLine();
            if (line == null) {
                fail("Stream ended before receiving " + expectedPrefix);
            }
            if (line.startsWith(expectedPrefix)) {
                return;
            }
        }
    }

    private static String drainUntilResult(TestClientSocket client, int questionId) throws IOException {
        String expectedPrefix = "RESULT\t" + questionId + "\t";
        while (true) {
            String line = client.readLine();
            if (line == null) {
                return null;
            }
            if (line.startsWith(expectedPrefix)) {
                return line;
            }
        }
    }
}
