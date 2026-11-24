package com.classpulse.resources;

import java.net.URL;
import java.time.Duration;

/** Result of one bounded real HTTP or HTTPS availability check. */
public record ResourceAvailability(
        URL resourceUrl,
        String httpMethod,
        Integer statusCode,
        String statusMessage,
        AvailabilityKind kind,
        Duration responseTime,
        String errorDetails) {

    public boolean hasHttpResponse() {
        return statusCode != null;
    }
}
