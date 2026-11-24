package com.classpulse.chat;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.BufferedReader;
import java.io.BufferedWriter;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.OutputStreamWriter;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

@Timeout(10)
class ChatServerTest {
    private ChatServer server;

    @AfterEach
    void stopServer() {
        if (server != null) {
            server.stop();
        }
    }

    @Test
    void serverStartsAndAcceptsARealTcpConnection() throws Exception {
        server = new ChatServer(0);
        server.start();

        try (Socket socket = new Socket("localhost", server.getPort());
                BufferedWriter writer = new BufferedWriter(
                        new OutputStreamWriter(socket.getOutputStream(), StandardCharsets.UTF_8));
                BufferedReader reader = new BufferedReader(
                        new InputStreamReader(socket.getInputStream(), StandardCharsets.UTF_8))) {
            writer.write("JOIN\tAlice\n");
            writer.flush();

            assertEquals("WELCOME\tAlice", reader.readLine());
            assertTrue(waitUntil(() -> server.getConnectedClientCount() == 1));
        }
    }

    @Test
    void threeClientsBroadcastBidirectionallyAndOneCanLeave() throws Exception {
        server = new ChatServer(0);
        server.start();
        RecordingListener aliceEvents = new RecordingListener();
        RecordingListener bobEvents = new RecordingListener();
        RecordingListener carolEvents = new RecordingListener();

        try (ChatClient alice = connectedClient("Alice", aliceEvents);
                ChatClient bob = connectedClient("Bob", bobEvents);
                ChatClient carol = connectedClient("Carol", carolEvents)) {
            assertTrue(waitUntil(() -> server.getConnectedClientCount() == 3));
            aliceEvents.messages.clear();
            bobEvents.messages.clear();
            carolEvents.messages.clear();

            alice.sendMessage("Hello class");
            assertEquals("Alice:Hello class", aliceEvents.messages.poll(2, TimeUnit.SECONDS));
            assertEquals("Alice:Hello class", bobEvents.messages.poll(2, TimeUnit.SECONDS));
            assertEquals("Alice:Hello class", carolEvents.messages.poll(2, TimeUnit.SECONDS));

            bob.sendMessage("Hi Alice");
            assertEquals("Bob:Hi Alice", aliceEvents.messages.poll(2, TimeUnit.SECONDS));
            assertEquals("Bob:Hi Alice", bobEvents.messages.poll(2, TimeUnit.SECONDS));
            assertEquals("Bob:Hi Alice", carolEvents.messages.poll(2, TimeUnit.SECONDS));

            carol.disconnect();
            assertTrue(waitUntil(() -> server.getConnectedClientCount() == 2));
            assertTrue(awaitContaining(aliceEvents.systemMessages, "Carol left"));

            bob.sendMessage("We are still connected");
            assertEquals("Bob:We are still connected", aliceEvents.messages.poll(2, TimeUnit.SECONDS));
            assertTrue(alice.isConnected());
            assertTrue(bob.isConnected());
        }
    }

    @Test
    void rejectsDuplicateUsernameWithoutDisconnectingOriginalClient() throws Exception {
        server = new ChatServer(0);
        server.start();
        RecordingListener firstEvents = new RecordingListener();

        try (ChatClient first = connectedClient("Student", firstEvents);
                ChatClient duplicate = new ChatClient(new RecordingListener())) {
            IOException error = assertThrows(IOException.class,
                    () -> duplicate.connect("localhost", server.getPort(), "Student"));

            assertTrue(error.getMessage().contains("already in use"));
            assertTrue(first.isConnected());
            assertEquals(1, server.getConnectedClientCount());
        }
    }

    @Test
    void serverShutdownDisconnectsClientsAndReleasesPort() throws Exception {
        server = new ChatServer(0);
        server.start();
        int port = server.getPort();
        RecordingListener listener = new RecordingListener();

        try (ChatClient client = connectedClient("Alice", listener)) {
            server.stop();
            assertTrue(listener.disconnected.await(2, TimeUnit.SECONDS));
            assertFalse(client.isConnected());

            try (ServerSocket replacement = new ServerSocket(port)) {
                assertEquals(port, replacement.getLocalPort());
            }
        }
    }

    private ChatClient connectedClient(String username, RecordingListener listener) throws IOException {
        ChatClient client = new ChatClient(listener);
        client.connect("localhost", server.getPort(), username);
        return client;
    }

    private static boolean awaitContaining(BlockingQueue<String> queue, String expected) throws InterruptedException {
        long deadline = System.nanoTime() + Duration.ofSeconds(2).toNanos();
        while (System.nanoTime() < deadline) {
            String value = queue.poll(100, TimeUnit.MILLISECONDS);
            if (value != null && value.contains(expected)) {
                return true;
            }
        }
        return false;
    }

    private static boolean waitUntil(CheckedBooleanSupplier condition) throws Exception {
        long deadline = System.nanoTime() + Duration.ofSeconds(2).toNanos();
        while (System.nanoTime() < deadline) {
            if (condition.getAsBoolean()) {
                return true;
            }
            Thread.sleep(10);
        }
        return condition.getAsBoolean();
    }

    @FunctionalInterface
    private interface CheckedBooleanSupplier {
        boolean getAsBoolean() throws Exception;
    }

    private static final class RecordingListener implements ChatClient.Listener {
        private final BlockingQueue<String> messages = new LinkedBlockingQueue<>();
        private final BlockingQueue<String> systemMessages = new LinkedBlockingQueue<>();
        private final java.util.concurrent.CountDownLatch disconnected =
                new java.util.concurrent.CountDownLatch(1);

        @Override
        public void onMessage(String username, String message) {
            messages.add(username + ":" + message);
        }

        @Override
        public void onSystemMessage(String message) {
            systemMessages.add(message);
        }

        @Override
        public void onDisconnected(String reason) {
            disconnected.countDown();
        }
    }
}
