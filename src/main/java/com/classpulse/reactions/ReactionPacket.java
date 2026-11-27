package com.classpulse.reactions;

import java.util.Objects;

/**
 * Immutable model representing a decoded UDP packet in the ClassPulse Reactions protocol.
 */
public final class ReactionPacket {

    private final String protocolVersion;
    private final ReactionPacketType type;
    private final String senderId;
    private final String displayName;
    private final long timestamp;
    private final String payload;

    public ReactionPacket(String protocolVersion,
                          ReactionPacketType type,
                          String senderId,
                          String displayName,
                          long timestamp,
                          String payload) {
        this.protocolVersion = Objects.requireNonNull(protocolVersion, "protocolVersion cannot be null");
        this.type = Objects.requireNonNull(type, "type cannot be null");
        this.senderId = Objects.requireNonNull(senderId, "senderId cannot be null");
        this.displayName = Objects.requireNonNull(displayName, "displayName cannot be null");
        this.timestamp = timestamp;
        this.payload = payload != null ? payload : "";
    }

    public String getProtocolVersion() {
        return protocolVersion;
    }

    public ReactionPacketType getType() {
        return type;
    }

    public String getSenderId() {
        return senderId;
    }

    public String getDisplayName() {
        return displayName;
    }

    public long getTimestamp() {
        return timestamp;
    }

    public String getPayload() {
        return payload;
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) return true;
        if (o == null || getClass() != o.getClass()) return false;
        ReactionPacket that = (ReactionPacket) o;
        return timestamp == that.timestamp
                && Objects.equals(protocolVersion, that.protocolVersion)
                && type == that.type
                && Objects.equals(senderId, that.senderId)
                && Objects.equals(displayName, that.displayName)
                && Objects.equals(payload, that.payload);
    }

    @Override
    public int hashCode() {
        return Objects.hash(protocolVersion, type, senderId, displayName, timestamp, payload);
    }

    @Override
    public String toString() {
        return "ReactionPacket{" +
                "protocolVersion='" + protocolVersion + '\'' +
                ", type=" + type +
                ", senderId='" + senderId + '\'' +
                ", displayName='" + displayName + '\'' +
                ", timestamp=" + timestamp +
                ", payload='" + payload + '\'' +
                '}';
    }
}
