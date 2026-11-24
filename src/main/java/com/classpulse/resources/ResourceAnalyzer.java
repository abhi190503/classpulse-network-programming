package com.classpulse.resources;

import java.net.UnknownHostException;
import java.time.Duration;
import java.util.Objects;

/** Coordinates parsing, real DNS lookup, and one real resource availability request. */
public final class ResourceAnalyzer {
    private final UrlValidator urlValidator;
    private final DnsResolver dnsResolver;
    private final ResourceAvailabilityChecker availabilityChecker;

    public ResourceAnalyzer() {
        this(new UrlValidator(), new DnsResolver(), new ResourceAvailabilityChecker());
    }

    ResourceAnalyzer(UrlValidator urlValidator, DnsResolver dnsResolver,
            ResourceAvailabilityChecker availabilityChecker) {
        this.urlValidator = Objects.requireNonNull(urlValidator, "urlValidator");
        this.dnsResolver = Objects.requireNonNull(dnsResolver, "dnsResolver");
        this.availabilityChecker = Objects.requireNonNull(availabilityChecker, "availabilityChecker");
    }

    public ResourceAnalysisResult analyze(String input) {
        UrlDetails details;
        try {
            details = urlValidator.validate(input);
        } catch (UrlValidationException exception) {
            return new ResourceAnalysisResult(null, null, null, exception.getMessage());
        }

        try {
            DnsResolution resolution = dnsResolver.resolve(details.hostname());
            return new ResourceAnalysisResult(details, resolution, availabilityChecker.check(details.url()), null);
        } catch (UnknownHostException exception) {
            return new ResourceAnalysisResult(details, null, dnsFailure(details, exception), null);
        }
    }

    private static ResourceAvailability dnsFailure(UrlDetails details, UnknownHostException exception) {
        String message = exception.getMessage();
        String detailsMessage = message == null || message.isBlank()
                ? "Unable to resolve the hostname."
                : message;
        return new ResourceAvailability(
                details.url(),
                "Not sent",
                null,
                null,
                AvailabilityKind.DNS_FAILURE,
                Duration.ZERO,
                detailsMessage);
    }
}
