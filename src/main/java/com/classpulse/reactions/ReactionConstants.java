package com.classpulse.reactions;

/**
 * Reaction constants and predefined emojis for the UDP Reactions module.
 */
public final class ReactionConstants {

    public static final int DEFAULT_PORT = 5002;
    public static final String PROTOCOL_VERSION = "CP1";
    public static final int MAX_PACKET_BYTES = 512;
    public static final int HEARTBEAT_INTERVAL_MS = 2000;
    public static final int PARTICIPANT_EXPIRATION_MS = 6000;

    public static final String[] SUPPORTED_EMOJIS = {
        "👍", "❤️", "😂", "👏", "🔥", "🎉", "😮", "😢"
    };

    private ReactionConstants() {
        // Prevent instantiation
    }
}
