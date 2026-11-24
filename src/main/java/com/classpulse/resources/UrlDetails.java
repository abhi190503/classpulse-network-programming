package com.classpulse.resources;

import java.net.URI;
import java.net.URL;

/** Parsed, display-ready details of a supported learning resource URL. */
public record UrlDetails(
        String originalUrl,
        URI uri,
        URL url,
        String scheme,
        String hostname,
        int explicitPort,
        int effectivePort,
        String path,
        String query,
        String fragment) {

    public boolean hasExplicitPort() {
        return explicitPort >= 0;
    }
}
