# UDP Reactions and Participant Status Module (`com.classpulse.reactions`)

Part of **ClassPulse – Interactive Classroom Application** (Planning ID: CP-02).

## Overview

The UDP Reactions module provides real-time, lightweight classroom reaction broadcasts and participant presence tracking using connectionless UDP datagrams (`java.net.DatagramSocket` and `java.net.DatagramPacket`).

- **Module Package:** `com.classpulse.reactions`
- **Default Port:** `5002` (UDP)
- **Protocol:** `CP1` delimiter-framed datagram protocol (`VERSION|TYPE|SENDER_ID|DISPLAY_NAME|TIMESTAMP|PAYLOAD`)
- **Transport:** Unicast / Peer-to-peer UDP datagram broadcast

---

## Architecture & Responsibilities

1. **`ReactionConstants`**
   - Core defaults: `DEFAULT_PORT = 5002`, `PROTOCOL_VERSION = "CP1"`, max packet buffer `512` bytes.
   - Heartbeat intervals (2s) and participant expiration window (6s).
   - Predefined emoji reactions: `👍`, `❤️`, `😂`, `👏`, `🔥`, `🎉`, `😮`, `😢`.

2. **`ReactionPacketType` & `ReactionPacket`**
   - Models the four core UDP datagram types: `ANNOUNCE`, `HEARTBEAT`, `REACTION`, and `LEAVE`.
   - Immutable packet representations with validation.

3. **`ReactionProtocol`**
   - Wire framing, parsing, and strict field validation.
   - Safely parses incoming datagram bytes and rejects malformed, oversized, or corrupted packets without terminating the receiver.

4. **`UdpTransportService`**
   - Low-level networking layer binding to `DatagramSocket` (supports port `0` for testing and `5002` default).
   - Dedicated daemon background thread executing blocking `socket.receive()` with `setSoTimeout(1000)` to ensure non-blocking shutdown.
   - Safe datagram transmission via `DatagramPacket`.

5. **`ReactionClientManager`**
   - Coordinates peer presence, periodic heartbeats (`HEARTBEAT`), and participant discovery (`ANNOUNCE`).
   - Tracks active peers via `ConcurrentHashMap<String, Participant>`.
   - Detects inactive participants whose heartbeats expire.
   - Handles graceful departures (`LEAVE`) and cleans up resources (threads, timers, sockets).

6. **`ReactionUI`**
   - Swing user interface featuring configuration, participant list, reaction feed, and clickable emoji buttons.
   - Dispatches all network events to the Swing Event Dispatch Thread (EDT) via `SwingUtilities.invokeLater()`.

---

## Running the Module

Run the Swing UI directly:

```bash
java -cp target/classes com.classpulse.reactions.ReactionUI
```

Multiple instances can run on the same machine by selecting port `0` (or different ports such as `5002`, `5003`) and connecting via the peer discovery box.
