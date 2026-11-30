package com.classpulse.reactions;

import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.SocketException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Core manager for the UDP Reactions module.
 *
 * <p>Orchestrates peer discovery, heartbeats, reaction broadcasting, and participant status tracking.</p>
 */
public class ReactionClientManager {

    private final String participantId;
    private final String displayName;
    private final InetAddress bindAddress;
    private final int targetDiscoveryPort;
    private final long heartbeatIntervalMs;
    private final long participantExpirationMs;

    private final UdpTransportService transportService;
    private final Map<String, Participant> participants = new ConcurrentHashMap<>();
    private final CopyOnWriteArrayList<ReactionEventListener> listeners = new CopyOnWriteArrayList<>();
    private final AtomicBoolean active = new AtomicBoolean(false);

    private ScheduledExecutorService scheduler;

    public ReactionClientManager(String displayName, int localPort) {
        this(UUID.randomUUID().toString().substring(0, 8), displayName, localPort, null, ReactionConstants.DEFAULT_PORT,
                ReactionConstants.HEARTBEAT_INTERVAL_MS, ReactionConstants.PARTICIPANT_EXPIRATION_MS);
    }

    public ReactionClientManager(String participantId,
                                 String displayName,
                                 int localPort,
                                 InetAddress bindAddress,
                                 int targetDiscoveryPort,
                                 long heartbeatIntervalMs,
                                 long participantExpirationMs) {
        this.participantId = ReactionProtocol.validateSenderId(participantId);
        this.displayName = ReactionProtocol.validateDisplayName(displayName);
        if (heartbeatIntervalMs <= 0) {
            throw new IllegalArgumentException("Heartbeat interval must be positive");
        }
        if (participantExpirationMs < 2) {
            throw new IllegalArgumentException("Participant expiration must be at least 2 milliseconds");
        }
        this.bindAddress = bindAddress;
        this.targetDiscoveryPort = targetDiscoveryPort;
        this.heartbeatIntervalMs = heartbeatIntervalMs;
        this.participantExpirationMs = participantExpirationMs;
        this.transportService = new UdpTransportService(localPort, bindAddress);
    }

    public void addListener(ReactionEventListener listener) {
        if (listener != null) {
            listeners.addIfAbsent(listener);
        }
    }

    public void removeListener(ReactionEventListener listener) {
        listeners.remove(listener);
    }

    public synchronized void start() throws SocketException {
        if (active.get()) {
            return;
        }

        transportService.start(this::handleIncomingPacket);
        try {
            scheduler = Executors.newSingleThreadScheduledExecutor(r -> {
                Thread t = new Thread(r, "ReactionManager-Scheduler-" + getBoundPort());
                t.setDaemon(true);
                return t;
            });
            active.set(true);

            // Broadcast ANNOUNCE to target port (e.g. 5002) and any already known peers
            announcePresence();

            // Schedule periodic heartbeat
            scheduler.scheduleAtFixedRate(this::sendHeartbeats,
                    heartbeatIntervalMs, heartbeatIntervalMs, TimeUnit.MILLISECONDS);

            // Schedule periodic participant expiration check
            scheduler.scheduleAtFixedRate(this::checkParticipantTimeouts,
                    participantExpirationMs / 2, participantExpirationMs / 2, TimeUnit.MILLISECONDS);
        } catch (RuntimeException e) {
            active.set(false);
            if (scheduler != null) {
                scheduler.shutdownNow();
            }
            transportService.stop();
            throw e;
        }

        notifyStatus("UDP reaction service started on port " + getBoundPort());
    }

    private void handleIncomingPacket(byte[] data, int length, InetSocketAddress senderAddress) {
        try {
            ReactionPacket packet = ReactionProtocol.decode(data, length);

            // Ignore echo packets from ourselves
            if (participantId.equals(packet.getSenderId())) {
                return;
            }

            processPacket(packet, senderAddress);

        } catch (IllegalArgumentException e) {
            // Malformed or invalid packet: log and do not crash receiver
            notifyError("Received invalid UDP packet from " + senderAddress + ": " + e.getMessage(), e);
        } catch (Exception e) {
            notifyError("Unexpected error handling UDP packet from " + senderAddress, e);
        }
    }

    private void processPacket(ReactionPacket packet, InetSocketAddress senderAddress) {
        String peerId = packet.getSenderId();
        long now = System.currentTimeMillis();

        switch (packet.getType()) {
            case ANNOUNCE -> {
                boolean isNew = !participants.containsKey(peerId);
                Participant peer = new Participant(peerId, packet.getDisplayName(), senderAddress, now);
                participants.put(peerId, peer);

                if (isNew) {
                    for (ReactionEventListener listener : listeners) {
                        listener.onParticipantJoined(peer);
                    }
                    // Respond directly with our own HEARTBEAT so the newly joined peer discovers us immediately
                    sendDirectPacket(ReactionPacketType.HEARTBEAT, "", senderAddress);
                } else {
                    for (ReactionEventListener listener : listeners) {
                        listener.onParticipantUpdated(peer);
                    }
                }
            }
            case HEARTBEAT -> {
                boolean isNew = !participants.containsKey(peerId);
                Participant peer = participants.computeIfAbsent(peerId,
                        k -> new Participant(peerId, packet.getDisplayName(), senderAddress, now));
                peer.updateHeartbeat(now);

                if (isNew) {
                    for (ReactionEventListener listener : listeners) {
                        listener.onParticipantJoined(peer);
                    }
                } else {
                    for (ReactionEventListener listener : listeners) {
                        listener.onParticipantUpdated(peer);
                    }
                }
            }
            case REACTION -> {
                // Ensure sender is registered
                Participant peer = participants.get(peerId);
                if (peer == null) {
                    peer = new Participant(peerId, packet.getDisplayName(), senderAddress, now);
                    participants.put(peerId, peer);
                    for (ReactionEventListener listener : listeners) {
                        listener.onParticipantJoined(peer);
                    }
                } else {
                    peer.updateHeartbeat(now);
                }

                for (ReactionEventListener listener : listeners) {
                    listener.onReactionReceived(packet, senderAddress);
                }
            }
            case LEAVE -> {
                Participant leaving = participants.remove(peerId);
                if (leaving != null) {
                    for (ReactionEventListener listener : listeners) {
                        listener.onParticipantLeft(leaving, "Graceful leave");
                    }
                }
            }
        }
    }

    public void sendReaction(String emoji) {
        ReactionProtocol.validateReactionEmoji(emoji);
        if (!active.get()) {
            throw new IllegalStateException("Service is not active");
        }

        ReactionPacket packet = new ReactionPacket(
                ReactionConstants.PROTOCOL_VERSION,
                ReactionPacketType.REACTION,
                participantId,
                displayName,
                System.currentTimeMillis(),
                emoji
        );

        byte[] encoded = ReactionProtocol.encode(packet);
        broadcastBytes(encoded);

        // Also notify our own listeners so our UI immediately reflects reactions we sent
        for (ReactionEventListener listener : listeners) {
            listener.onReactionReceived(packet, new InetSocketAddress(getBoundAddress(), getBoundPort()));
        }
    }

    private void announcePresence() {
        ReactionPacket packet = new ReactionPacket(
                ReactionConstants.PROTOCOL_VERSION,
                ReactionPacketType.ANNOUNCE,
                participantId,
                displayName,
                System.currentTimeMillis(),
                ""
        );
        byte[] encoded = ReactionProtocol.encode(packet);
        broadcastBytes(encoded);
    }

    private void sendHeartbeats() {
        if (!active.get()) {
            return;
        }

        ReactionPacket packet = new ReactionPacket(
                ReactionConstants.PROTOCOL_VERSION,
                ReactionPacketType.HEARTBEAT,
                participantId,
                displayName,
                System.currentTimeMillis(),
                ""
        );
        byte[] encoded = ReactionProtocol.encode(packet);
        broadcastBytes(encoded);
    }

    private void checkParticipantTimeouts() {
        if (!active.get()) {
            return;
        }

        long now = System.currentTimeMillis();
        List<Participant> timedOut = new ArrayList<>();

        for (Participant participant : participants.values()) {
            if (participant.isExpired(now, participantExpirationMs)) {
                timedOut.add(participant);
            }
        }

        for (Participant p : timedOut) {
            if (participants.remove(p.getParticipantId(), p)) {
                for (ReactionEventListener listener : listeners) {
                    listener.onParticipantLeft(p, "Heartbeat timeout (inactive)");
                }
            }
        }
    }

    private void broadcastBytes(byte[] data) {
        Set<InetSocketAddress> destinations = new LinkedHashSet<>();

        // The configured discovery endpoint can also become a discovered peer. Build one
        // destination set so a single logical broadcast never sends two datagrams there.
        if (targetDiscoveryPort > 0 && targetDiscoveryPort != getBoundPort()) {
            try {
                InetAddress targetAddr = bindAddress != null ? bindAddress : InetAddress.getByName("127.0.0.1");
                destinations.add(new InetSocketAddress(targetAddr, targetDiscoveryPort));
            } catch (IOException ignored) {
                // If target port is not listening yet, UDP silently drops; expected
            }
        }

        for (Participant peer : participants.values()) {
            destinations.add(peer.getAddress());
        }

        for (InetSocketAddress destination : destinations) {
            try {
                transportService.send(data, destination);
            } catch (IOException e) {
                notifyError("Failed sending datagram to " + destination + ": " + e.getMessage(), e);
            }
        }
    }

    public void addDirectPeer(InetSocketAddress peerAddress) {
        Objects.requireNonNull(peerAddress, "peerAddress cannot be null");
        // Send ANNOUNCE directly to this peer
        ReactionPacket packet = new ReactionPacket(
                ReactionConstants.PROTOCOL_VERSION,
                ReactionPacketType.ANNOUNCE,
                participantId,
                displayName,
                System.currentTimeMillis(),
                ""
        );
        try {
            transportService.send(ReactionProtocol.encode(packet), peerAddress);
        } catch (IOException e) {
            notifyError("Failed to announce to direct peer " + peerAddress + ": " + e.getMessage(), e);
        }
    }

    private void sendDirectPacket(ReactionPacketType type, String payload, InetSocketAddress destination) {
        try {
            ReactionPacket packet = new ReactionPacket(
                    ReactionConstants.PROTOCOL_VERSION,
                    type,
                    participantId,
                    displayName,
                    System.currentTimeMillis(),
                    payload
            );
            transportService.send(ReactionProtocol.encode(packet), destination);
        } catch (IOException e) {
            notifyError("Failed sending direct " + type + " packet to " + destination + ": " + e.getMessage(), e);
        }
    }

    public synchronized void stop() {
        if (!active.compareAndSet(true, false)) {
            return;
        }

        // Send graceful LEAVE before closing
        try {
            ReactionPacket leavePacket = new ReactionPacket(
                    ReactionConstants.PROTOCOL_VERSION,
                    ReactionPacketType.LEAVE,
                    participantId,
                    displayName,
                    System.currentTimeMillis(),
                    ""
            );
            byte[] encoded = ReactionProtocol.encode(leavePacket);
            broadcastBytes(encoded);
        } catch (Exception ignored) {
        }

        if (scheduler != null && !scheduler.isShutdown()) {
            scheduler.shutdown();
            try {
                if (!scheduler.awaitTermination(800, TimeUnit.MILLISECONDS)) {
                    scheduler.shutdownNow();
                }
            } catch (InterruptedException e) {
                scheduler.shutdownNow();
                Thread.currentThread().interrupt();
            }
        }

        transportService.stop();
        participants.clear();
        notifyStatus("UDP reaction service stopped");
    }

    private void notifyStatus(String message) {
        for (ReactionEventListener listener : listeners) {
            listener.onStatusMessage(message);
        }
    }

    private void notifyError(String error, Throwable cause) {
        for (ReactionEventListener listener : listeners) {
            listener.onError(error, cause);
        }
    }

    public boolean isActive() {
        return active.get() && transportService.isRunning();
    }

    public int getBoundPort() {
        return transportService.getLocalPort();
    }

    public InetAddress getBoundAddress() {
        InetAddress addr = transportService.getLocalAddress();
        if (addr == null || addr.isAnyLocalAddress()) {
            try {
                return InetAddress.getByName("127.0.0.1");
            } catch (Exception e) {
                return addr;
            }
        }
        return addr;
    }

    public String getParticipantId() {
        return participantId;
    }

    public String getDisplayName() {
        return displayName;
    }

    public Map<String, Participant> getActiveParticipants() {
        return Collections.unmodifiableMap(participants);
    }
}
