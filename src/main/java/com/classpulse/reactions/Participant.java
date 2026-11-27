package com.classpulse.reactions;

import java.net.InetSocketAddress;
import java.util.Objects;

/**
 * Represents an active participant in the UDP Reactions module.
 */
public final class Participant {

    private final String participantId;
    private final String displayName;
    private final InetSocketAddress address;
    private volatile long lastHeartbeatTime;

    public Participant(String participantId, String displayName, InetSocketAddress address, long lastHeartbeatTime) {
        this.participantId = Objects.requireNonNull(participantId, "participantId cannot be null");
        this.displayName = Objects.requireNonNull(displayName, "displayName cannot be null");
        this.address = Objects.requireNonNull(address, "address cannot be null");
        this.lastHeartbeatTime = lastHeartbeatTime;
    }

    public String getParticipantId() {
        return participantId;
    }

    public String getDisplayName() {
        return displayName;
    }

    public InetSocketAddress getAddress() {
        return address;
    }

    public long getLastHeartbeatTime() {
        return lastHeartbeatTime;
    }

    public void updateHeartbeat(long timestamp) {
        this.lastHeartbeatTime = timestamp;
    }

    public boolean isExpired(long now, long expirationWindowMs) {
        return (now - lastHeartbeatTime) > expirationWindowMs;
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) return true;
        if (o == null || getClass() != o.getClass()) return false;
        Participant that = (Participant) o;
        return Objects.equals(participantId, that.participantId);
    }

    @Override
    public int hashCode() {
        return Objects.hash(participantId);
    }

    @Override
    public String toString() {
        return displayName + " (" + address.getHostString() + ":" + address.getPort() + ")";
    }
}
