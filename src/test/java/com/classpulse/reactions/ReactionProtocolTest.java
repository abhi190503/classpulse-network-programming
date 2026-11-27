package com.classpulse.reactions;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.nio.charset.StandardCharsets;

import static org.junit.jupiter.api.Assertions.*;

class ReactionProtocolTest {

    @Test
    @DisplayName("Encode and decode valid REACTION packet")
    void testEncodeAndDecodeReaction() {
        long now = System.currentTimeMillis();
        ReactionPacket packet = new ReactionPacket(
                ReactionConstants.PROTOCOL_VERSION,
                ReactionPacketType.REACTION,
                "user-101",
                "Alice",
                now,
                "👍"
        );

        byte[] encoded = ReactionProtocol.encode(packet);
        assertNotNull(encoded);
        assertTrue(encoded.length > 0);

        ReactionPacket decoded = ReactionProtocol.decode(encoded, encoded.length);
        assertEquals(packet, decoded);
        assertEquals("👍", decoded.getPayload());
        assertEquals("Alice", decoded.getDisplayName());
        assertEquals(ReactionPacketType.REACTION, decoded.getType());
    }

    @Test
    @DisplayName("Encode and decode valid ANNOUNCE packet")
    void testEncodeAndDecodeAnnounce() {
        long now = System.currentTimeMillis();
        ReactionPacket packet = new ReactionPacket(
                ReactionConstants.PROTOCOL_VERSION,
                ReactionPacketType.ANNOUNCE,
                "user-202",
                "Bob",
                now,
                ""
        );

        byte[] encoded = ReactionProtocol.encode(packet);
        ReactionPacket decoded = ReactionProtocol.decode(encoded, encoded.length);
        assertEquals(packet, decoded);
        assertEquals(ReactionPacketType.ANNOUNCE, decoded.getType());
    }

    @Test
    @DisplayName("Encode and decode valid HEARTBEAT packet")
    void testEncodeAndDecodeHeartbeat() {
        long now = System.currentTimeMillis();
        ReactionPacket packet = new ReactionPacket(
                ReactionConstants.PROTOCOL_VERSION,
                ReactionPacketType.HEARTBEAT,
                "user-303",
                "Charlie",
                now,
                ""
        );

        byte[] encoded = ReactionProtocol.encode(packet);
        ReactionPacket decoded = ReactionProtocol.decode(encoded, encoded.length);
        assertEquals(packet, decoded);
        assertEquals(ReactionPacketType.HEARTBEAT, decoded.getType());
    }

    @Test
    @DisplayName("Encode and decode valid LEAVE packet")
    void testEncodeAndDecodeLeave() {
        long now = System.currentTimeMillis();
        ReactionPacket packet = new ReactionPacket(
                ReactionConstants.PROTOCOL_VERSION,
                ReactionPacketType.LEAVE,
                "user-404",
                "Dana",
                now,
                ""
        );

        byte[] encoded = ReactionProtocol.encode(packet);
        ReactionPacket decoded = ReactionProtocol.decode(encoded, encoded.length);
        assertEquals(packet, decoded);
        assertEquals(ReactionPacketType.LEAVE, decoded.getType());
    }

    @ParameterizedTest
    @ValueSource(strings = {"👍", "❤️", "😂", "👏", "🔥", "🎉", "😮", "😢"})
    @DisplayName("All supported emojis are accepted")
    void testSupportedEmojis(String emoji) {
        assertTrue(ReactionProtocol.isSupportedEmoji(emoji));
        assertEquals(emoji, ReactionProtocol.validateReactionEmoji(emoji));
    }

    @Test
    @DisplayName("Reject unsupported emoji in reaction packet")
    void testRejectUnsupportedEmoji() {
        assertFalse(ReactionProtocol.isSupportedEmoji("💀"));
        assertThrows(IllegalArgumentException.class, () -> ReactionProtocol.validateReactionEmoji("💀"));

        ReactionPacket invalidPacket = new ReactionPacket(
                ReactionConstants.PROTOCOL_VERSION,
                ReactionPacketType.REACTION,
                "user-1",
                "Alice",
                System.currentTimeMillis(),
                "💀"
        );
        assertThrows(IllegalArgumentException.class, () -> ReactionProtocol.encode(invalidPacket));
    }

    @Test
    @DisplayName("Reject malformed packet data with missing fields")
    void testRejectMissingFields() {
        byte[] malformed = "CP1|REACTION|user-1".getBytes(StandardCharsets.UTF_8);
        IllegalArgumentException ex = assertThrows(IllegalArgumentException.class,
                () -> ReactionProtocol.decode(malformed, malformed.length));
        assertTrue(ex.getMessage().contains("expected 6 fields"));
    }

    @Test
    @DisplayName("Reject packet with unsupported protocol version")
    void testRejectUnsupportedVersion() {
        byte[] invalidVersion = "CP2|ANNOUNCE|u1|Alice|1000|".getBytes(StandardCharsets.UTF_8);
        IllegalArgumentException ex = assertThrows(IllegalArgumentException.class,
                () -> ReactionProtocol.decode(invalidVersion, invalidVersion.length));
        assertTrue(ex.getMessage().contains("Unsupported protocol version"));
    }

    @Test
    @DisplayName("Reject packet with unknown packet type")
    void testRejectUnknownType() {
        byte[] unknownType = "CP1|DESTROY|u1|Alice|1000|".getBytes(StandardCharsets.UTF_8);
        IllegalArgumentException ex = assertThrows(IllegalArgumentException.class,
                () -> ReactionProtocol.decode(unknownType, unknownType.length));
        assertTrue(ex.getMessage().contains("Unknown or invalid packet type"));
    }

    @Test
    @DisplayName("Reject packet with invalid timestamp")
    void testRejectInvalidTimestamp() {
        byte[] badTimestamp = "CP1|ANNOUNCE|u1|Alice|not-a-number|".getBytes(StandardCharsets.UTF_8);
        assertThrows(IllegalArgumentException.class,
                () -> ReactionProtocol.decode(badTimestamp, badTimestamp.length));

        byte[] negativeTimestamp = "CP1|ANNOUNCE|u1|Alice|-50|".getBytes(StandardCharsets.UTF_8);
        assertThrows(IllegalArgumentException.class,
                () -> ReactionProtocol.decode(negativeTimestamp, negativeTimestamp.length));
    }

    @Test
    @DisplayName("Reject empty or null display name")
    void testRejectInvalidDisplayName() {
        assertThrows(NullPointerException.class, () -> ReactionProtocol.validateDisplayName(null));
        assertThrows(IllegalArgumentException.class, () -> ReactionProtocol.validateDisplayName(""));
        assertThrows(IllegalArgumentException.class, () -> ReactionProtocol.validateDisplayName("   "));
        assertThrows(IllegalArgumentException.class, () -> ReactionProtocol.validateDisplayName("A".repeat(30)));
    }

    @Test
    @DisplayName("Reject packets exceeding maximum byte size")
    void testRejectExcessivelyLargePackets() {
        byte[] huge = new byte[ReactionConstants.MAX_PACKET_BYTES + 10];
        assertThrows(IllegalArgumentException.class, () -> ReactionProtocol.decode(huge, huge.length));
    }

    @Test
    @DisplayName("Reject null or empty input to decode")
    void testRejectNullOrEmpty() {
        assertThrows(IllegalArgumentException.class, () -> ReactionProtocol.decode(null, 0));
        assertThrows(IllegalArgumentException.class, () -> ReactionProtocol.decode(new byte[0], 0));
    }
}
