package com.classpulse.reactions;

import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.HashSet;
import java.util.Objects;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Encoder, decoder, and validator for the ClassPulse UDP Reactions protocol.
 *
 * <p>Format: {@code VERSION|TYPE|SENDER_ID|DISPLAY_NAME|TIMESTAMP|PAYLOAD}</p>
 * <p>Example: {@code CP1|REACTION|uuid-1234|Alice|1700000000000|👍}</p>
 */
public final class ReactionProtocol {

    public static final String DELIMITER = "|";
    public static final String DELIMITER_REGEX = "\\|";
    public static final int EXPECTED_FIELD_COUNT = 6;
    public static final int MAX_DISPLAY_NAME_LENGTH = 24;
    public static final int MAX_SENDER_ID_LENGTH = 64;

    private static final Pattern SENDER_ID_PATTERN = Pattern.compile("^[A-Za-z0-9_-]{1,64}$");
    private static final Pattern DISPLAY_NAME_PATTERN = Pattern.compile("^[A-Za-z0-9 _.-]{1,24}$");
    private static final Set<String> ALLOWED_EMOJIS = new HashSet<>(Arrays.asList(ReactionConstants.SUPPORTED_EMOJIS));

    private ReactionProtocol() {
        // Prevent instantiation
    }

    public static byte[] encode(ReactionPacket packet) {
        Objects.requireNonNull(packet, "packet cannot be null");
        validatePacket(packet);

        String raw = String.join(DELIMITER,
                packet.getProtocolVersion(),
                packet.getType().name(),
                packet.getSenderId(),
                packet.getDisplayName(),
                String.valueOf(packet.getTimestamp()),
                packet.getPayload()
        );

        byte[] bytes = raw.getBytes(StandardCharsets.UTF_8);
        if (bytes.length > ReactionConstants.MAX_PACKET_BYTES) {
            throw new IllegalArgumentException("Encoded packet exceeds maximum allowed size of "
                    + ReactionConstants.MAX_PACKET_BYTES + " bytes (actual: " + bytes.length + ")");
        }
        return bytes;
    }

    public static ReactionPacket decode(byte[] data, int length) {
        if (data == null || length <= 0) {
            throw new IllegalArgumentException("Packet data cannot be null or empty");
        }
        if (length > ReactionConstants.MAX_PACKET_BYTES) {
            throw new IllegalArgumentException("Packet size (" + length + " bytes) exceeds maximum of "
                    + ReactionConstants.MAX_PACKET_BYTES + " bytes");
        }

        String raw = new String(data, 0, length, StandardCharsets.UTF_8);
        String[] parts = raw.split(DELIMITER_REGEX, -1);
        if (parts.length != EXPECTED_FIELD_COUNT) {
            throw new IllegalArgumentException("Malformed packet: expected " + EXPECTED_FIELD_COUNT
                    + " fields, got " + parts.length);
        }

        String version = parts[0];
        if (!ReactionConstants.PROTOCOL_VERSION.equals(version)) {
            throw new IllegalArgumentException("Unsupported protocol version: " + version);
        }

        ReactionPacketType type;
        try {
            type = ReactionPacketType.valueOf(parts[1]);
        } catch (IllegalArgumentException e) {
            throw new IllegalArgumentException("Unknown or invalid packet type: " + parts[1], e);
        }

        String senderId = parts[2];
        validateSenderId(senderId);

        String displayName = parts[3];
        validateDisplayName(displayName);

        long timestamp;
        try {
            timestamp = Long.parseLong(parts[4]);
            if (timestamp <= 0) {
                throw new IllegalArgumentException("Timestamp must be positive: " + timestamp);
            }
        } catch (NumberFormatException e) {
            throw new IllegalArgumentException("Invalid timestamp number format: " + parts[4], e);
        }

        String payload = parts[5];
        if (type == ReactionPacketType.REACTION) {
            validateReactionEmoji(payload);
        }

        return new ReactionPacket(version, type, senderId, displayName, timestamp, payload);
    }

    public static void validatePacket(ReactionPacket packet) {
        if (!ReactionConstants.PROTOCOL_VERSION.equals(packet.getProtocolVersion())) {
            throw new IllegalArgumentException("Invalid protocol version: " + packet.getProtocolVersion());
        }
        validateSenderId(packet.getSenderId());
        validateDisplayName(packet.getDisplayName());
        if (packet.getTimestamp() <= 0) {
            throw new IllegalArgumentException("Timestamp must be positive");
        }
        if (packet.getType() == ReactionPacketType.REACTION) {
            validateReactionEmoji(packet.getPayload());
        }
    }

    public static String validateSenderId(String senderId) {
        String val = Objects.requireNonNull(senderId, "senderId cannot be null").trim();
        if (!SENDER_ID_PATTERN.matcher(val).matches()) {
            throw new IllegalArgumentException("Invalid sender ID: must match [A-Za-z0-9_-]{1,64}");
        }
        return val;
    }

    public static String validateDisplayName(String displayName) {
        String val = Objects.requireNonNull(displayName, "displayName cannot be null").trim();
        if (val.isEmpty() || !DISPLAY_NAME_PATTERN.matcher(val).matches()) {
            throw new IllegalArgumentException("Display name must be 1-" + MAX_DISPLAY_NAME_LENGTH
                    + " characters and contain only letters, numbers, spaces, dots, underscores, or hyphens");
        }
        return val;
    }

    public static String validateReactionEmoji(String emoji) {
        String val = Objects.requireNonNull(emoji, "reaction emoji cannot be null").trim();
        if (!ALLOWED_EMOJIS.contains(val)) {
            throw new IllegalArgumentException("Unsupported or invalid reaction emoji: " + val);
        }
        return val;
    }

    public static boolean isSupportedEmoji(String emoji) {
        return emoji != null && ALLOWED_EMOJIS.contains(emoji.trim());
    }
}
