package com.classpulse.resources;

/** Indicates that user-provided text is not an absolute HTTP or HTTPS URL. */
public final class UrlValidationException extends Exception {
    public UrlValidationException(String message) {
        super(message);
    }

    public UrlValidationException(String message, Throwable cause) {
        super(message, cause);
    }
}
