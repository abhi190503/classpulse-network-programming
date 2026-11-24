package com.classpulse.resources;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.sun.net.httpserver.HttpServer;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import org.junit.jupiter.api.Test;

class ResourceAnalyzerTest {
    @Test
    void producesStructuredResultsForAValidLocalResource() throws Exception {
        try (TestServer server = TestServer.start()) {
            ResourceAnalyzer analyzer = new ResourceAnalyzer();
            ResourceAnalysisResult result = analyzer.analyze(server.url());

            assertTrue(result.isValidUrl());
            assertEquals("127.0.0.1", result.urlDetails().hostname());
            assertFalse(result.dnsResolution().addresses().isEmpty());
            assertEquals(200, result.availability().statusCode());
            assertEquals(AvailabilityKind.SUCCESS, result.availability().kind());
        }
    }

    @Test
    void rejectsInvalidUrlsWithoutDnsOrHttpWork() {
        ResourceAnalysisResult result = new ResourceAnalyzer().analyze("not a url");

        assertFalse(result.isValidUrl());
        assertNull(result.dnsResolution());
        assertNull(result.availability());
    }

    @Test
    void representsDnsFailureAsAStructuredAvailabilityFailure() {
        DnsResolver resolver = new DnsResolver(hostname -> {
            throw new java.net.UnknownHostException(hostname);
        });
        ResourceAnalyzer analyzer = new ResourceAnalyzer(
                new UrlValidator(), resolver, new ResourceAvailabilityChecker());

        ResourceAnalysisResult result = analyzer.analyze("https://missing.invalid/resource");

        assertTrue(result.isValidUrl());
        assertNull(result.dnsResolution());
        assertEquals(AvailabilityKind.DNS_FAILURE, result.availability().kind());
        assertEquals("Not sent", result.availability().httpMethod());
    }

    private static final class TestServer implements AutoCloseable {
        private final HttpServer server;
        private final ExecutorService executor;

        private TestServer(HttpServer server, ExecutorService executor) {
            this.server = server;
            this.executor = executor;
        }

        static TestServer start() throws Exception {
            HttpServer server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
            ExecutorService executor = Executors.newSingleThreadExecutor();
            server.setExecutor(executor);
            server.createContext("/resource", exchange -> {
                exchange.sendResponseHeaders(200, -1);
                exchange.close();
            });
            server.start();
            return new TestServer(server, executor);
        }

        String url() {
            return "http://127.0.0.1:" + server.getAddress().getPort() + "/resource?topic=dns#overview";
        }

        @Override
        public void close() {
            server.stop(0);
            executor.shutdownNow();
        }
    }
}
