package com.classpulse.resources;

/** User-facing classifications for real HTTP responses and network failures. */
public enum AvailabilityKind {
    SUCCESS("Successful response"),
    REDIRECT("Redirect response"),
    CLIENT_ERROR("Client error"),
    SERVER_ERROR("Server error"),
    DNS_FAILURE("DNS failure"),
    CONNECTION_FAILURE("Connection failed"),
    CONNECTION_TIMEOUT("Connection timeout"),
    READ_TIMEOUT("Read timeout"),
    TLS_FAILURE("TLS/SSL failure"),
    NETWORK_ERROR("Network error");

    private final String displayName;

    AvailabilityKind(String displayName) {
        this.displayName = displayName;
    }

    public String displayName() {
        return displayName;
    }
}
