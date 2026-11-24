package com.classpulse.resources;

import java.net.InetAddress;
import java.util.stream.Collectors;

/** Formats structured results for the Swing display without exposing stack traces. */
final class ResourceResultFormatter {
    private static final String NONE = "None";

    private ResourceResultFormatter() {
    }

    static String urlInformation(ResourceAnalysisResult result) {
        if (!result.isValidUrl()) {
            return "Invalid URL: " + result.validationError();
        }
        UrlDetails details = result.urlDetails();
        return "Original URL: " + details.originalUrl() + "\n"
                + "Protocol / Scheme: " + details.scheme() + "\n"
                + "Hostname: " + details.hostname() + "\n"
                + "Explicit Port: " + (details.hasExplicitPort() ? details.explicitPort() : NONE) + "\n"
                + "Effective Port: " + details.effectivePort() + "\n"
                + "Path: " + valueOrNone(details.path()) + "\n"
                + "Query: " + valueOrNone(details.query()) + "\n"
                + "Fragment: " + valueOrNone(details.fragment());
    }

    static String dnsInformation(ResourceAnalysisResult result) {
        if (!result.isValidUrl()) {
            return "No DNS lookup was performed.";
        }
        if (result.dnsResolution() == null) {
            return "DNS Failure: " + result.availability().errorDetails();
        }
        String addresses = result.dnsResolution().addresses().stream()
                .map(InetAddress::getHostAddress)
                .collect(Collectors.joining("\n"));
        return "Hostname: " + result.dnsResolution().hostname() + "\nResolved IP Addresses:\n" + addresses;
    }

    static String availabilityInformation(ResourceAnalysisResult result) {
        if (!result.isValidUrl()) {
            return "No network request was sent.";
        }
        ResourceAvailability availability = result.availability();
        StringBuilder output = new StringBuilder()
                .append("Resource URL: ").append(availability.resourceUrl()).append("\n")
                .append("HTTP Method: ").append(availability.httpMethod()).append("\n")
                .append("Availability: ").append(availability.kind().displayName()).append("\n")
                .append("Response Time: ").append(availability.responseTime().toMillis()).append(" ms");
        if (availability.hasHttpResponse()) {
            output.append("\nHTTP Status Code: ").append(availability.statusCode())
                    .append("\nHTTP Status Message: ").append(valueOrNone(availability.statusMessage()));
        }
        if (availability.errorDetails() != null) {
            output.append("\nError Details: ").append(availability.errorDetails());
        }
        return output.toString();
    }

    private static String valueOrNone(String value) {
        return value == null || value.isBlank() ? NONE : value;
    }
}
