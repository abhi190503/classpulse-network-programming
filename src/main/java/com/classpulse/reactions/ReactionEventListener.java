package com.classpulse.reactions;

import java.net.InetSocketAddress;

/**
 * Event listener interface for receiving UDP reactions, participant changes, and status messages.
 */
public interface ReactionEventListener {

    /**
     * Triggered when a reaction packet is received.
     */
    void onReactionReceived(ReactionPacket packet, InetSocketAddress senderAddress);

    /**
     * Triggered when a participant joins or is discovered.
     */
    void onParticipantJoined(Participant participant);

    /**
     * Triggered when a participant updates their heartbeat or status.
     */
    void onParticipantUpdated(Participant participant);

    /**
     * Triggered when a participant gracefully leaves or times out.
     */
    void onParticipantLeft(Participant participant, String reason);

    /**
     * Triggered when an informative status message is produced.
     */
    void onStatusMessage(String message);

    /**
     * Triggered when an error or malformed packet occurs.
     */
    void onError(String errorMessage, Throwable cause);
}
