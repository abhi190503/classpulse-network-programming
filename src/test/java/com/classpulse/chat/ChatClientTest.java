package com.classpulse.chat;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.net.ServerSocket;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

@Timeout(10)
class ChatClientTest {
    @Test
    void rejectsInvalidUsernameMessageAndAddressInputs() {
        try (ChatClient client = new ChatClient(new ChatClient.Listener() {
        })) {

            assertThrows(IllegalArgumentException.class, () -> client.connect("", 5001, "Alice"));
            assertThrows(IllegalArgumentException.class, () -> client.connect("localhost", 0, "Alice"));
            assertThrows(IllegalArgumentException.class, () -> client.connect("localhost", 5001, "bad name"));
            assertThrows(IllegalStateException.class, () -> client.sendMessage("hello"));
        }
    }

    @Test
    void rejectsEmptyAndOversizedMessagesWhileKeepingConnectionAlive() throws Exception {
        try (ChatServer server = new ChatServer(0)) {
            server.start();
            try (ChatClient client = new ChatClient(new ChatClient.Listener() {
            })) {
                client.connect("localhost", server.getPort(), "Alice");

                assertThrows(IllegalArgumentException.class, () -> client.sendMessage("   "));
                assertThrows(IllegalArgumentException.class,
                        () -> client.sendMessage("x".repeat(ChatProtocol.MAX_MESSAGE_LENGTH + 1)));
                assertTrue(client.isConnected());
            }
        }
    }

    @Test
    void reportsServerUnavailableWithoutLeavingClientConnected() throws Exception {
        int unusedPort;
        try (ServerSocket temporary = new ServerSocket(0)) {
            unusedPort = temporary.getLocalPort();
        }
        try (ChatClient client = new ChatClient(new ChatClient.Listener() {
        })) {

            assertThrows(IOException.class,
                    () -> client.connect("localhost", unusedPort, "Alice", (int) TimeUnit.SECONDS.toMillis(1)));
            assertFalse(client.isConnected());
        }
    }
}
