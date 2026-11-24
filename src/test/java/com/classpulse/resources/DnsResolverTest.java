package com.classpulse.resources;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.net.InetAddress;
import java.net.UnknownHostException;
import org.junit.jupiter.api.Test;

class DnsResolverTest {
    @Test
    void resolvesLoopbackUsingTheRealJavaDnsApi() throws Exception {
        DnsResolution resolution = new DnsResolver().resolve("localhost");

        assertEquals("localhost", resolution.hostname());
        assertFalse(resolution.addresses().isEmpty());
        assertTrueContainsLoopback(resolution);
    }

    @Test
    void preservesAllAddressesReturnedByTheLookup() throws Exception {
        InetAddress ipv4 = InetAddress.getByName("127.0.0.1");
        InetAddress ipv6 = InetAddress.getByName("::1");
        DnsResolver resolver = new DnsResolver(hostname -> new InetAddress[] {ipv4, ipv6});

        DnsResolution resolution = resolver.resolve("loopback.test");

        assertEquals(2, resolution.addresses().size());
        assertEquals(ipv4, resolution.addresses().get(0));
        assertEquals(ipv6, resolution.addresses().get(1));
    }

    @Test
    void exposesUnknownHostFailures() {
        DnsResolver resolver = new DnsResolver(hostname -> {
            throw new UnknownHostException(hostname);
        });

        assertThrows(UnknownHostException.class, () -> resolver.resolve("missing.invalid"));
    }

    private static void assertTrueContainsLoopback(DnsResolution resolution) {
        boolean hasLoopback = resolution.addresses().stream().anyMatch(InetAddress::isLoopbackAddress);
        if (!hasLoopback) {
            throw new AssertionError("localhost did not resolve to a loopback address");
        }
    }
}
