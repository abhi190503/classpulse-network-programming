package com.classpulse.resources;

import java.net.URI;
import java.net.URISyntaxException;
import java.net.URL;
import java.util.Locale;

/** Validates and extracts information from absolute HTTP and HTTPS URLs. */
public final class UrlValidator {
    public UrlDetails validate(String input) throws UrlValidationException {
        if (input == null || input.isBlank()) {
            throw new UrlValidationException("Enter a valid HTTP or HTTPS URL.");
        }
        if (!input.equals(input.strip())) {
            throw new UrlValidationException("URL must not start or end with whitespace.");
        }

        URI uri;
        try {
            uri = new URI(input);
        } catch (URISyntaxException exception) {
            throw new UrlValidationException("Invalid URL syntax.", exception);
        }

        if (!uri.isAbsolute()) {
            throw new UrlValidationException("URL must include an HTTP or HTTPS scheme.");
        }

        String scheme = uri.getScheme();
        if (scheme == null || !(scheme.equalsIgnoreCase("http") || scheme.equalsIgnoreCase("https"))) {
            throw new UrlValidationException("Only HTTP and HTTPS URLs are supported.");
        }
        if (uri.isOpaque()) {
            throw new UrlValidationException("URL must include a hostname.");
        }

        String hostname = uri.getHost();
        if (hostname == null || hostname.isBlank()) {
            throw new UrlValidationException("URL must include a hostname.");
        }
        hostname = stripIpv6Brackets(hostname);

        int explicitPort = uri.getPort();
        if (explicitPort > 65_535) {
            throw new UrlValidationException("URL port must be between 0 and 65535.");
        }
        int effectivePort = explicitPort >= 0 ? explicitPort : defaultPort(scheme);

        try {
            URL url = uri.toURL();
            return new UrlDetails(
                    input,
                    uri,
                    url,
                    scheme.toLowerCase(Locale.ROOT),
                    hostname,
                    explicitPort,
                    effectivePort,
                    emptyToNull(uri.getRawPath()),
                    emptyToNull(uri.getRawQuery()),
                    emptyToNull(uri.getRawFragment()));
        } catch (Exception exception) {
            throw new UrlValidationException("Invalid URL structure.", exception);
        }
    }

    private static String stripIpv6Brackets(String hostname) {
        if (hostname.startsWith("[") && hostname.endsWith("]")) {
            return hostname.substring(1, hostname.length() - 1);
        }
        return hostname;
    }

    private static int defaultPort(String scheme) {
        return scheme.equalsIgnoreCase("https") ? 443 : 80;
    }

    private static String emptyToNull(String value) {
        return value == null || value.isEmpty() ? null : value;
    }
}
