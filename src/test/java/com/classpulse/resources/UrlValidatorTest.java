package com.classpulse.resources;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

import org.junit.jupiter.api.Test;

class UrlValidatorTest {
    private final UrlValidator validator = new UrlValidator();

    @Test
    void parsesHttpUrlWithAllSupportedComponents() throws Exception {
        UrlDetails details = validator.validate("http://example.test:8080/guide/page?q=java#dns");

        assertEquals("http", details.scheme());
        assertEquals("example.test", details.hostname());
        assertEquals(8080, details.explicitPort());
        assertEquals(8080, details.effectivePort());
        assertEquals("/guide/page", details.path());
        assertEquals("q=java", details.query());
        assertEquals("dns", details.fragment());
    }

    @Test
    void appliesHttpsDefaultPortAndUsesUriToUrl() throws Exception {
        UrlDetails details = validator.validate("https://example.test/resource");

        assertEquals(443, details.effectivePort());
        assertFalse(details.hasExplicitPort());
        assertEquals("https", details.url().getProtocol());
    }

    @Test
    void supportsIpv6LiteralHosts() throws Exception {
        UrlDetails details = validator.validate("http://[::1]:8080/resource");

        assertEquals("::1", details.hostname());
        assertEquals(8080, details.effectivePort());
    }

    @Test
    void treatsAbsentOptionalComponentsAsNull() throws Exception {
        UrlDetails details = validator.validate("http://example.test");

        assertEquals(80, details.effectivePort());
        assertNull(details.path());
        assertNull(details.query());
        assertNull(details.fragment());
    }

    @Test
    void rejectsInvalidInputBeforeNetworking() {
        assertInvalid(null);
        assertInvalid("   ");
        assertInvalid("example.test/path");
        assertInvalid("http:/missing-host");
        assertInvalid("ftp://example.test/resource");
        assertInvalid("http://example.test:70000/resource");
        assertInvalid("http://example.test/has space");
        assertInvalid(" https://example.test");
    }

    private void assertInvalid(String input) {
        assertThrows(UrlValidationException.class, () -> validator.validate(input));
    }
}
