package com.classpulse.chat;

import java.io.IOException;
import java.io.Reader;
import java.util.Objects;
import java.util.regex.Pattern;

/** Internal validation and framing rules for the classroom chat line protocol. */
final class ChatProtocol {
    static final int MAX_USERNAME_LENGTH = 24;
    static final int MAX_MESSAGE_LENGTH = 1_000;
    static final int MAX_PROTOCOL_LINE_LENGTH = MAX_MESSAGE_LENGTH + MAX_USERNAME_LENGTH + 32;

    static final String JOIN = "JOIN\t";
    static final String MESSAGE = "MESSAGE\t";
    static final String QUIT = "QUIT";
    static final String WELCOME = "WELCOME\t";
    static final String SYSTEM = "SYSTEM\t";
    static final String ERROR = "ERROR\t";

    private static final Pattern USERNAME_PATTERN = Pattern.compile("[A-Za-z0-9][A-Za-z0-9_.-]{0,23}");

    private ChatProtocol() {
    }

    static String validateUsername(String username) {
        String value = Objects.requireNonNull(username, "Username is required").trim();
        if (!USERNAME_PATTERN.matcher(value).matches()) {
            throw new IllegalArgumentException(
                    "Username must be 1-24 characters and use only letters, numbers, dot, underscore, or hyphen");
        }
        return value;
    }

    static String validateMessage(String message) {
        String value = Objects.requireNonNull(message, "Message is required").trim();
        if (value.isEmpty()) {
            throw new IllegalArgumentException("Message cannot be empty");
        }
        if (value.length() > MAX_MESSAGE_LENGTH) {
            throw new IllegalArgumentException("Message cannot exceed " + MAX_MESSAGE_LENGTH + " characters");
        }
        if (value.indexOf('\n') >= 0 || value.indexOf('\r') >= 0) {
            throw new IllegalArgumentException("Message must be a single line");
        }
        return value;
    }

    /**
     * Reads one protocol line without allowing an unbounded {@code BufferedReader.readLine()} allocation.
     */
    static String readLine(Reader reader) throws IOException {
        StringBuilder line = new StringBuilder();
        while (true) {
            int next = reader.read();
            if (next == -1) {
                return line.isEmpty() ? null : line.toString();
            }
            if (next == '\n') {
                return line.toString();
            }
            if (next == '\r') {
                continue;
            }
            if (line.length() >= MAX_PROTOCOL_LINE_LENGTH) {
                throw new IOException("Protocol line exceeds the allowed length");
            }
            line.append((char) next);
        }
    }
}
