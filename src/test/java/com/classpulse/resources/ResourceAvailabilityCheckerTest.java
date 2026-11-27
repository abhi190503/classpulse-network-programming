package com.classpulse.resources;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpHandler;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.URI;
import java.net.URL;
import java.time.Duration;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Test;

class ResourceAvailabilityCheckerTest {
    private final ResourceAvailabilityChecker checker = new ResourceAvailabilityChecker(
            Duration.ofSeconds(1), Duration.ofSeconds(1));

    @Test
    void classifiesSuccessfulResponses() throws Exception {
        try (LocalHttpServer server = LocalHttpServer.start(exchange -> respond(exchange, 200))) {
            ResourceAvailability result = checker.check(server.url("/ok"));

            assertEquals("HEAD", result.httpMethod());
            assertEquals(200, result.statusCode());
            assertEquals(AvailabilityKind.SUCCESS, result.kind());
            assertTrue(result.responseTime().toNanos() > 0);
        }
    }

    @Test
    void reportsRedirectAndHttpErrorResponsesWithoutFollowingRedirects() throws Exception {
        try (LocalHttpServer redirectServer = LocalHttpServer.start(exchange -> respond(exchange, 302));
                LocalHttpServer notFoundServer = LocalHttpServer.start(exchange -> respond(exchange, 404));
                LocalHttpServer errorServer = LocalHttpServer.start(exchange -> respond(exchange, 500))) {
            assertEquals(AvailabilityKind.REDIRECT, checker.check(redirectServer.url("/redirect")).kind());
            assertEquals(404, checker.check(notFoundServer.url("/missing")).statusCode());
            assertEquals(AvailabilityKind.CLIENT_ERROR, checker.check(notFoundServer.url("/missing")).kind());
            assertEquals(AvailabilityKind.SERVER_ERROR, checker.check(errorServer.url("/error")).kind());
        }
    }

    @Test
    void fallsBackToGetWhenHeadIsUnsupported() throws Exception {
        AtomicReference<String> method = new AtomicReference<>();
        try (LocalHttpServer server = LocalHttpServer.start(exchange -> {
            method.set(exchange.getRequestMethod());
            respond(exchange, "HEAD".equals(exchange.getRequestMethod()) ? 405 : 200);
        })) {
            ResourceAvailability result = checker.check(server.url("/head-fallback"));

            assertEquals("GET", result.httpMethod());
            assertEquals(200, result.statusCode());
            assertEquals("GET", method.get());
        }
    }

    @Test
    void reportsConnectionFailureWithoutInventingAnHttpStatus() throws Exception {
        int unusedPort;
        try (ServerSocket socket = new ServerSocket(0, 1, InetAddress.getLoopbackAddress())) {
            unusedPort = socket.getLocalPort();
        }

        ResourceAvailability result = checker.check(
                URI.create("http://127.0.0.1:" + unusedPort + "/").toURL());

        assertEquals(AvailabilityKind.CONNECTION_FAILURE, result.kind());
        assertNull(result.statusCode());
        assertFalse(result.hasHttpResponse());
    }

    @Test
    void reportsReadTimeout() throws Exception {
        ResourceAvailabilityChecker shortTimeoutChecker = new ResourceAvailabilityChecker(
                Duration.ofSeconds(1), Duration.ofMillis(100));
        try (LocalHttpServer server = LocalHttpServer.start(exchange -> {
            try {
                Thread.sleep(500);
                respond(exchange, 200);
            } catch (InterruptedException exception) {
                Thread.currentThread().interrupt();
            }
        })) {
            ResourceAvailability result = shortTimeoutChecker.check(server.url("/slow"));

            assertEquals(AvailabilityKind.READ_TIMEOUT, result.kind());
            assertNull(result.statusCode());
        }
    }

    private static void respond(HttpExchange exchange, int statusCode) throws IOException {
        exchange.sendResponseHeaders(statusCode, -1);
        exchange.close();
    }

    private static final class LocalHttpServer implements AutoCloseable {
        private final HttpServer server;
        private final ExecutorService executor;

        private LocalHttpServer(HttpServer server, ExecutorService executor) {
            this.server = server;
            this.executor = executor;
        }

        static LocalHttpServer start(HttpHandler handler) throws IOException {
            HttpServer server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
            ExecutorService executor = Executors.newCachedThreadPool();
            server.setExecutor(executor);
            server.createContext("/", handler);
            server.start();
            return new LocalHttpServer(server, executor);
        }

        URL url(String path) throws IOException {
            return URI.create("http://127.0.0.1:" + server.getAddress().getPort() + path).toURL();
        }

        @Override
        public void close() {
            server.stop(0);
            executor.shutdownNow();
        }
    }
}
