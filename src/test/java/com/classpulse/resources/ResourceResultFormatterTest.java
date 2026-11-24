package com.classpulse.resources;

import static org.junit.jupiter.api.Assertions.assertTrue;

import java.net.URL;
import java.time.Duration;
import org.junit.jupiter.api.Test;

class ResourceResultFormatterTest {
    @Test
    void formatsValidationFailuresForTheUser() {
        ResourceAnalysisResult result = new ResourceAnalysisResult(null, null, null, "Enter a valid HTTP or HTTPS URL.");

        assertTrue(ResourceResultFormatter.urlInformation(result).startsWith("Invalid URL:"));
        assertTrue(ResourceResultFormatter.dnsInformation(result).contains("No DNS lookup"));
        assertTrue(ResourceResultFormatter.availabilityInformation(result).contains("No network request"));
    }

    @Test
    void formatsHttpResponsesAndOptionalUrlComponents() throws Exception {
        UrlDetails details = new UrlDetails(
                "http://example.test", new java.net.URI("http://example.test"), new URL("http://example.test"),
                "http", "example.test", -1, 80, null, null, null);
        ResourceAvailability availability = new ResourceAvailability(
                details.url(), "HEAD", 404, "Not Found", AvailabilityKind.CLIENT_ERROR,
                Duration.ofMillis(12), null);
        ResourceAnalysisResult result = new ResourceAnalysisResult(details, null, availability, null);

        assertTrue(ResourceResultFormatter.urlInformation(result).contains("Explicit Port: None"));
        assertTrue(ResourceResultFormatter.availabilityInformation(result).contains("HTTP Status Code: 404"));
        assertTrue(ResourceResultFormatter.availabilityInformation(result).contains("Client error"));
    }
}
