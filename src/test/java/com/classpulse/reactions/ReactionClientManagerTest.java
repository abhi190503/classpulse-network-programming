package com.classpulse.reactions;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.*;

class ReactionClientManagerTest {

    private ReactionClientManager clientA;
    private ReactionClientManager clientB;

    @AfterEach
    void tearDown() {
        if (clientA != null) {
            clientA.stop();
        }
        if (clientB != null) {
            clientB.stop();
        }
    }

    @Test
    @DisplayName("Scheduler intervals must be positive and usable")
    void testInvalidSchedulerIntervalsRejected() {
        assertThrows(IllegalArgumentException.class, () ->
                new ReactionClientManager("clientA", "Alice", 0, null, 0, 0, 1000));
        assertThrows(IllegalArgumentException.class, () ->
                new ReactionClientManager("clientA", "Alice", 0, null, 0, 1000, 1));
    }

    @Test
    @DisplayName("Two independent clients discover each other via UDP datagrams")
    void testClientDiscoveryAndHeartbeat() throws Exception {
        InetAddress localhost = InetAddress.getByName("127.0.0.1");

        clientA = new ReactionClientManager("clientA", "Alice", 0, localhost, 0, 1000, 3000);
        clientB = new ReactionClientManager("clientB", "Bob", 0, localhost, 0, 1000, 3000);

        CountDownLatch bDiscoveredByA = new CountDownLatch(1);
        CountDownLatch aDiscoveredByB = new CountDownLatch(1);

        clientA.addListener(new ReactionEventListenerAdapter() {
            @Override
            public void onParticipantJoined(Participant participant) {
                if ("clientB".equals(participant.getParticipantId())) {
                    bDiscoveredByA.countDown();
                }
            }
        });

        clientB.addListener(new ReactionEventListenerAdapter() {
            @Override
            public void onParticipantJoined(Participant participant) {
                if ("clientA".equals(participant.getParticipantId())) {
                    aDiscoveredByB.countDown();
                }
            }
        });

        clientA.start();
        clientB.start();

        // Direct connect client A to client B's ephemeral port
        clientA.addDirectPeer(new InetSocketAddress(localhost, clientB.getBoundPort()));

        assertTrue(bDiscoveredByA.await(3, TimeUnit.SECONDS), "Client A should discover Bob");
        assertTrue(aDiscoveredByB.await(3, TimeUnit.SECONDS), "Client B should discover Alice");

        assertTrue(clientA.getActiveParticipants().containsKey("clientB"));
        assertTrue(clientB.getActiveParticipants().containsKey("clientA"));
    }

    @Test
    @DisplayName("Emoji reaction sent from Client A is received by Client B")
    void testReactionTransmission() throws Exception {
        InetAddress localhost = InetAddress.getByName("127.0.0.1");

        clientA = new ReactionClientManager("user1", "Alice", 0, localhost, 0, 1000, 3000);
        clientB = new ReactionClientManager("user2", "Bob", 0, localhost, 0, 1000, 3000);

        CountDownLatch reactionLatch = new CountDownLatch(1);
        AtomicReference<ReactionPacket> receivedPacket = new AtomicReference<>();

        clientB.addListener(new ReactionEventListenerAdapter() {
            @Override
            public void onReactionReceived(ReactionPacket packet, InetSocketAddress senderAddress) {
                if ("user1".equals(packet.getSenderId())) {
                    receivedPacket.set(packet);
                    reactionLatch.countDown();
                }
            }
        });

        clientA.start();
        clientB.start();

        clientA.addDirectPeer(new InetSocketAddress(localhost, clientB.getBoundPort()));

        // Give a moment for mutual discovery
        Thread.sleep(200);

        clientA.sendReaction("🔥");

        assertTrue(reactionLatch.await(3, TimeUnit.SECONDS), "Reaction should be received by Bob");
        assertNotNull(receivedPacket.get());
        assertEquals("🔥", receivedPacket.get().getPayload());
        assertEquals("Alice", receivedPacket.get().getDisplayName());
    }

    @Test
    @DisplayName("Participant timeout marks inactive client offline after expiration")
    void testParticipantExpiration() throws Exception {
        InetAddress localhost = InetAddress.getByName("127.0.0.1");

        // Short expiration window for deterministic testing: 800ms
        clientA = new ReactionClientManager("clientA", "Alice", 0, localhost, 0, 500, 800);
        clientB = new ReactionClientManager("clientB", "Bob", 0, localhost, 0, 500, 800);

        CountDownLatch leftLatch = new CountDownLatch(1);

        clientA.addListener(new ReactionEventListenerAdapter() {
            @Override
            public void onParticipantLeft(Participant participant, String reason) {
                if ("clientB".equals(participant.getParticipantId())) {
                    leftLatch.countDown();
                }
            }
        });

        clientA.start();
        clientB.start();

        clientA.addDirectPeer(new InetSocketAddress(localhost, clientB.getBoundPort()));
        Thread.sleep(200);

        // Abruptly stop Client B without graceful leave
        clientB.stop();

        // Within ~1.5 seconds, clientA's expiration scheduler should detect Bob is gone
        assertTrue(leftLatch.await(3, TimeUnit.SECONDS), "Client A should detect Client B timeout");
        assertFalse(clientA.getActiveParticipants().containsKey("clientB"));
    }

    @Test
    @DisplayName("Graceful leave packet immediately notifies peer")
    void testGracefulLeave() throws Exception {
        InetAddress localhost = InetAddress.getByName("127.0.0.1");

        clientA = new ReactionClientManager("clientA", "Alice", 0, localhost, 0, 1000, 5000);
        clientB = new ReactionClientManager("clientB", "Bob", 0, localhost, 0, 1000, 5000);

        CountDownLatch leaveLatch = new CountDownLatch(1);
        AtomicReference<String> leaveReason = new AtomicReference<>();

        clientA.addListener(new ReactionEventListenerAdapter() {
            @Override
            public void onParticipantLeft(Participant participant, String reason) {
                if ("clientB".equals(participant.getParticipantId())) {
                    leaveReason.set(reason);
                    leaveLatch.countDown();
                }
            }
        });

        clientA.start();
        clientB.start();

        clientA.addDirectPeer(new InetSocketAddress(localhost, clientB.getBoundPort()));
        Thread.sleep(200);

        // Graceful stop on clientB broadcasts LEAVE
        clientB.stop();

        assertTrue(leaveLatch.await(2, TimeUnit.SECONDS), "Client A should receive graceful leave");
        assertEquals("Graceful leave", leaveReason.get());
    }

    // Lightweight adapter to keep tests clean
    private static class ReactionEventListenerAdapter implements ReactionEventListener {
        @Override
        public void onReactionReceived(ReactionPacket packet, InetSocketAddress senderAddress) {}
        @Override
        public void onParticipantJoined(Participant participant) {}
        @Override
        public void onParticipantUpdated(Participant participant) {}
        @Override
        public void onParticipantLeft(Participant participant, String reason) {}
        @Override
        public void onStatusMessage(String message) {}
        @Override
        public void onError(String errorMessage, Throwable cause) {}
    }
}
