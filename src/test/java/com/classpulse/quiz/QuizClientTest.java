package com.classpulse.quiz;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import java.io.IOException;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.*;

@Timeout(15)
class QuizClientTest {

    private QuizServer server;
    private int port;

    @BeforeEach
    void setUp() throws IOException {
        server = new QuizServer(0);
        server.start();
        port = server.getPort();
    }

    @AfterEach
    void tearDown() {
        if (server != null) {
            server.close();
        }
    }

    @Test
    void testClientLifecycleAndEvents() throws Exception {
        CountDownLatch welcomeLatch = new CountDownLatch(1);
        CountDownLatch questionLatch = new CountDownLatch(1);
        CountDownLatch resultLatch = new CountDownLatch(1);
        CountDownLatch leaderboardLatch = new CountDownLatch(1);

        AtomicReference<String> welcomedUser = new AtomicReference<>();
        AtomicReference<QuizQuestion> receivedQuestion = new AtomicReference<>();
        AtomicBoolean resultCorrect = new AtomicBoolean(false);
        AtomicInteger finalScore = new AtomicInteger(0);

        QuizEventListener listener = new QuizEventListener() {
            @Override
            public void onConnected(String host, int port) {
            }

            @Override
            public void onWelcome(String username, int totalQuestions) {
                welcomedUser.set(username);
                welcomeLatch.countDown();
            }

            @Override
            public void onQuestion(QuizQuestion question, int totalQuestions) {
                receivedQuestion.set(question);
                questionLatch.countDown();
            }

            @Override
            public void onResult(int questionId, boolean correct, int correctOptionIndex, int earnedPoints, int totalScore) {
                resultCorrect.set(correct);
                finalScore.set(totalScore);
                resultLatch.countDown();
            }

            @Override
            public void onLeaderboard(List<QuizLeaderboardEntry> leaderboard) {
                if (!leaderboard.isEmpty()) {
                    leaderboardLatch.countDown();
                }
            }

            @Override
            public void onQuizOver(String summary) {
            }

            @Override
            public void onSystemMessage(String message) {
            }

            @Override
            public void onError(String errorMessage) {
            }

            @Override
            public void onDisconnected(String reason) {
            }
        };

        try (QuizClient client = new QuizClient("localhost", port, "TestStudent", listener)) {
            assertEquals("TestStudent", client.getUsername());
            assertEquals("localhost", client.getHost());
            assertEquals(port, client.getPort());

            client.connect();
            assertTrue(client.isConnected());

            assertTrue(welcomeLatch.await(5, TimeUnit.SECONDS), "Should receive welcome message");
            assertEquals("TestStudent", welcomedUser.get());

            assertTrue(questionLatch.await(5, TimeUnit.SECONDS), "Should receive question #1");
            assertNotNull(receivedQuestion.get());
            assertEquals(1, receivedQuestion.get().getId());

            // Answer question #1 with correct option
            QuizQuestion q1 = server.getQuestions().get(0);
            client.sendAnswer(1, q1.getCorrectOptionIndex());

            assertTrue(resultLatch.await(5, TimeUnit.SECONDS), "Should receive answer result");
            assertTrue(resultCorrect.get());
            assertEquals(QuizServer.POINTS_PER_CORRECT_ANSWER, finalScore.get());

            assertTrue(leaderboardLatch.await(5, TimeUnit.SECONDS), "Should receive leaderboard update");

            client.sendQuit();
            assertFalse(client.isConnected());
        }
    }

    @Test
    void testClientConnectionFailureToInvalidPort() {
        QuizEventListener noop = new QuizEventListener() {
            public void onConnected(String host, int port) {}
            public void onWelcome(String username, int totalQuestions) {}
            public void onQuestion(QuizQuestion question, int totalQuestions) {}
            public void onResult(int questionId, boolean correct, int correctOptionIndex, int earnedPoints, int totalScore) {}
            public void onLeaderboard(List<QuizLeaderboardEntry> leaderboard) {}
            public void onQuizOver(String summary) {}
            public void onSystemMessage(String message) {}
            public void onError(String errorMessage) {}
            public void onDisconnected(String reason) {}
        };

        assertThrows(IOException.class, () -> {
            try (QuizClient badClient = new QuizClient("localhost", 65534, "Ghost", noop)) {
                badClient.connect();
            }
        });
    }
}
