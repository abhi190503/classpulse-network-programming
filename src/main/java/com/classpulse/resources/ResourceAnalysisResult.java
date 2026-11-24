package com.classpulse.resources;

/** Combined output from validation, DNS resolution, and availability checking. */
public record ResourceAnalysisResult(
        UrlDetails urlDetails,
        DnsResolution dnsResolution,
        ResourceAvailability availability,
        String validationError) {

    public boolean isValidUrl() {
        return urlDetails != null;
    }
}
