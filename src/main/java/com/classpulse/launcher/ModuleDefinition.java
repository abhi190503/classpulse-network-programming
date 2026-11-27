package com.classpulse.launcher;

/** Stable launcher metadata for each independently implemented networking module. */
public enum ModuleDefinition {
    CHAT("TCP Classroom Chat", "TCP sockets and multi-client message broadcasting", "5001/TCP"),
    REACTIONS("UDP Live Reactions & Online Status", "UDP datagrams, peer discovery, and presence heartbeats", "5002/UDP"),
    QUIZ("Multithreaded Live Quiz", "Concurrent TCP clients, quiz state, and live scoring", "5003/TCP"),
    RESOURCES("URL/DNS Learning Resource Hub", "URI parsing, DNS resolution, and HTTP availability", "Outbound network (5004 only in tests)"),
    FEEDBACK("SSL/TLS Secure Feedback", "Verified TLS sockets and encrypted feedback submission", "5005/TLS-TCP");

    private final String title;
    private final String concept;
    private final String endpoint;

    ModuleDefinition(String title, String concept, String endpoint) {
        this.title = title;
        this.concept = concept;
        this.endpoint = endpoint;
    }

    public String title() {
        return title;
    }

    public String concept() {
        return concept;
    }

    public String endpoint() {
        return endpoint;
    }
}
