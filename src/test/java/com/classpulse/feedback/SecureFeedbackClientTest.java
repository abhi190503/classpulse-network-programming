package com.classpulse.feedback;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;

import javax.net.ssl.SSLContext;
import javax.net.ssl.SSLException;
import javax.net.ssl.SSLHandshakeException;
import javax.net.ssl.SSLServerSocket;
import javax.net.ssl.SSLSocket;
import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.io.PrintStream;
import java.net.SocketException;
import java.net.SocketTimeoutException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.GeneralSecurityException;
import java.security.KeyStore;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Real JSSE connections verify trust, hostname checks, protocol handling, and cleanup. */
@Timeout(20)
class SecureFeedbackClientTest {

    private static final String OK = "OK: Feedback received securely.";
    private static final int CLIENT_TIMEOUT_MILLIS = 1_500;

    @TempDir
    static Path certificateDirectory;

    private static char[] password;
    private static Path trustedStore;
    private static SSLContext serverContext;
    private static SSLContext trustedContext;
    private static SSLContext untrustedContext;
    private static SSLContext expiredServerContext;
    private static SSLContext expiredClientContext;

    @BeforeAll
    static void createCertificates() throws Exception {
        password = UUID.randomUUID().toString().toCharArray();
        Path serverStore = generateKeyStore("feedback-server");
        Path unrelatedStore = generateKeyStore("unrelated-server");
        serverContext = SecureFeedbackServer.createSslContext(serverStore, password);
        trustedStore = exportTrustStore(serverStore, "feedback-server");
        trustedContext = SecureFeedbackClient.createSslContext(trustedStore, password);
        untrustedContext = SecureFeedbackClient.createSslContext(
                exportTrustStore(unrelatedStore, "unrelated-server"), password);
        Path expiredStore = generateKeyStore("expired-server", true);
        expiredServerContext = SecureFeedbackServer.createSslContext(expiredStore, password);
        expiredClientContext = SecureFeedbackClient.createSslContext(
                exportTrustStore(expiredStore, "expired-server"), password);
    }

    @AfterAll
    static void clearPassword() {
        if (password != null) {
            Arrays.fill(password, '\0');
        }
    }

    @ParameterizedTest
    @ValueSource(strings = {"TLSv1.2", "TLSv1.3"})
    void sendsUtf8ThroughVerifiedTlsAndClosesTheConnection(String protocol) throws Exception {
        String feedback = "Clear explanation. \u0dc3\u0dca\u0dad\u0dd4\u0dad\u0dd2\u0dba\u0dd2!";
        AtomicReference<String> received = new AtomicReference<>();
        try (TlsPeer peer = new TlsPeer(protocol, (socket, reader) -> {
            socket.startHandshake();
            received.set(reader.readLine());
            writeReply(socket, (OK + "\n").getBytes(StandardCharsets.UTF_8));
            assertEquals(-1, reader.read(), "Client must close after one response");
        })) {
            var result = client(peer).sendFeedback(feedback);
            assertEquals(OK, result.response());
            assertEquals(protocol, result.protocol());
            assertFalse(result.cipherSuite().contains("NULL"));
            peer.await();
            assertEquals(feedback, received.get());
        }
    }

    @Test
    void interoperatesWithTheStandaloneFeedbackServer() throws Exception {
        ExecutorService executor = Executors.newSingleThreadExecutor();
        try (PrintStream discarded = new PrintStream(OutputStream.nullOutputStream());
             SecureFeedbackServer server = new SecureFeedbackServer(serverContext, 0, 5_000, discarded, discarded)) {
            Future<?> serving = executor.submit(() -> {
                server.serve();
                return null;
            });
            try {
                var client = new SecureFeedbackClient(trustedContext, "localhost", server.getPort());
                assertEquals(OK, client.sendFeedback("Feedback sent by the production client.").response());
            } finally {
                server.close();
                serving.get(5, TimeUnit.SECONDS);
            }
        } finally {
            executor.shutdownNow();
            assertTrue(executor.awaitTermination(5, TimeUnit.SECONDS));
        }
    }

    @Test
    @Timeout(60)
    void consoleEntryPointLoadsTrustAndSendsFeedbackWithoutServerSecrets() throws Exception {
        String feedback = "Standalone client feedback. \u0dc3\u0dca\u0dad\u0dd4\u0dad\u0dd2\u0dba\u0dd2!";
        AtomicReference<String> received = new AtomicReference<>();
        // A fresh JVM may spend several seconds initializing its secure random source.
        try (TlsPeer peer = new TlsPeer("TLSv1.3", 30_000, (socket, reader) -> {
            socket.startHandshake();
            received.set(reader.readLine());
            writeReply(socket, (OK + "\n").getBytes(StandardCharsets.UTF_8));
        })) {
            String executable = System.getProperty("os.name").startsWith("Windows") ? "java.exe" : "java";
            Path log = certificateDirectory.resolve("client-console.log");
            ProcessBuilder builder = new ProcessBuilder(
                    Path.of(System.getProperty("java.home"), "bin", executable).toString(),
                    "-cp", System.getProperty("java.class.path"), SecureFeedbackClient.class.getName(),
                    "localhost", Integer.toString(peer.port())
            ).redirectErrorStream(true).redirectOutput(log.toFile());
            builder.environment().put("CLASSPULSE_TLS_TRUSTSTORE", trustedStore.toString());
            builder.environment().put("CLASSPULSE_TLS_TRUSTSTORE_PASSWORD", new String(password));
            builder.environment().remove("CLASSPULSE_TLS_KEYSTORE");
            builder.environment().remove("CLASSPULSE_TLS_KEYSTORE_PASSWORD");
            Process process = builder.start();
            try {
                try (OutputStream input = process.getOutputStream()) {
                    input.write((feedback + "\n").getBytes(StandardCharsets.UTF_8));
                }
                boolean finished = process.waitFor(40, TimeUnit.SECONDS);
                String output = Files.readString(log, StandardCharsets.UTF_8);
                assertTrue(finished, () -> "Console client must exit after one submission. Output: " + output);
                assertEquals(0, process.exitValue(), () -> "Console client failed: " + output);
                assertTrue(output.contains("Verified TLSv1.3"));
                assertTrue(output.contains(OK));
                peer.await();
                assertEquals(feedback, received.get());
            } finally {
                if (process.isAlive()) {
                    process.destroyForcibly();
                    assertTrue(process.waitFor(5, TimeUnit.SECONDS));
                }
            }
        }
    }

    @Test
    void acceptsTheExactByteLimitAndNormalTabs() throws Exception {
        String feedback = "x".repeat(SecureFeedbackServer.MAX_FEEDBACK_BYTES - 1) + "\t";
        try (TlsPeer peer = replyingPeer((OK + "\r\n").getBytes(StandardCharsets.UTF_8))) {
            assertEquals(OK, client(peer).sendFeedback(feedback).response());
            peer.await();
        }
    }

    static Stream<String> invalidFeedback() {
        return Stream.of("", "  \t ", "Two\nlines", "Two\rlines", "Hidden\u001b[31mtext",
                "Hidden\u0000text", "Unicode\u2028separator", "Unicode\u2029separator", "\ud800",
                "x".repeat(SecureFeedbackServer.MAX_FEEDBACK_BYTES + 1),
                "\u00e9".repeat(SecureFeedbackServer.MAX_FEEDBACK_BYTES / 2 + 1));
    }

    @ParameterizedTest
    @MethodSource("invalidFeedback")
    void rejectsInvalidFeedbackBeforeAttemptingAConnection(String feedback) {
        var client = new SecureFeedbackClient(trustedContext, "127.0.0.1", 1, CLIENT_TIMEOUT_MILLIS);
        assertThrows(IllegalArgumentException.class, () -> client.sendFeedback(feedback));
    }

    @Test
    void returnsAnExplicitServerRejectionWithoutClaimingSuccess() throws Exception {
        String rejection = "ERROR: Feedback cannot be empty.";
        try (TlsPeer peer = replyingPeer((rejection + "\n").getBytes(StandardCharsets.UTF_8))) {
            assertEquals(rejection, client(peer).sendFeedback("A valid message rejected by the peer.").response());
            peer.await();
        }
    }

    @Test
    void rejectsAnUntrustedCertificate() throws Exception {
        try (TlsPeer peer = rejectingHandshakePeer()) {
            var client = new SecureFeedbackClient(untrustedContext, "localhost", peer.port(), 5_000);
            assertThrows(SSLHandshakeException.class, () -> client.sendFeedback("Must remain private."));
            peer.await();
        }
    }

    @Test
    void rejectsTheWrongHostnameEvenWhenTheCertificateIsTrusted() throws Exception {
        // The temporary certificate deliberately has only DNS:localhost in its SAN.
        try (TlsPeer peer = rejectingHandshakePeer()) {
            var client = new SecureFeedbackClient(trustedContext, "127.0.0.1", peer.port(), 5_000);
            assertThrows(SSLHandshakeException.class, () -> client.sendFeedback("Must remain private."));
            peer.await();
        }
    }

    @Test
    void rejectsAnExpiredCertificateEvenWhenDirectlyPinnedInTheTruststore() throws Exception {
        try (TlsPeer peer = new TlsPeer(expiredServerContext, "TLSv1.2", (socket, reader) -> {
            try {
                socket.startHandshake();
                assertEquals(-1, reader.read(), "Expired peers must never receive feedback");
            } catch (SSLException | SocketException expected) {
                // The provider may reject expiry during the handshake or the client may close afterward.
            }
        })) {
            var client = new SecureFeedbackClient(expiredClientContext, "localhost", peer.port(), 5_000);
            assertThrows(SSLHandshakeException.class, () -> client.sendFeedback("Must remain private."));
            peer.await();
        }
    }

    static Stream<byte[]> invalidReplies() {
        return Stream.of(
                new byte[0],
                OK.getBytes(StandardCharsets.UTF_8),
                "Unexpected confirmation\n".getBytes(StandardCharsets.UTF_8),
                new byte[]{(byte) 0xc3, (byte) 0x28, '\n'},
                "OK: \u001b[31mFeedback received securely.\n".getBytes(StandardCharsets.UTF_8),
                ("x".repeat(SecureFeedbackClient.MAX_RESPONSE_BYTES + 1) + "\n").getBytes(StandardCharsets.UTF_8)
        );
    }

    @ParameterizedTest
    @MethodSource("invalidReplies")
    void rejectsMalformedOversizedOrIncompleteReplies(byte[] reply) throws Exception {
        try (TlsPeer peer = replyingPeer(reply)) {
            assertThrows(IOException.class, () -> client(peer).sendFeedback("Valid feedback."));
            peer.await();
        }
    }

    @Test
    void timesOutWaitingForAReplyAndClosesTheSocket() throws Exception {
        try (TlsPeer peer = new TlsPeer("TLSv1.3", (socket, reader) -> {
            socket.startHandshake();
            assertEquals("Valid feedback.", reader.readLine());
            assertEquals(-1, reader.read(), "Timed-out client must close its socket");
        })) {
            var client = new SecureFeedbackClient(trustedContext, "localhost", peer.port(), CLIENT_TIMEOUT_MILLIS);
            assertThrows(SocketTimeoutException.class, () -> client.sendFeedback("Valid feedback."));
            peer.await();
        }
    }

    @Test
    void timesOutWhenThePeerNeverCompletesTheHandshake() throws Exception {
        CountDownLatch releasePeer = new CountDownLatch(1);
        try (TlsPeer peer = new TlsPeer("TLSv1.3", (socket, reader) ->
                assertTrue(releasePeer.await(5, TimeUnit.SECONDS)))) {
            try {
                var client = new SecureFeedbackClient(trustedContext, "localhost", peer.port(), CLIENT_TIMEOUT_MILLIS);
                assertThrows(SocketTimeoutException.class, () -> client.sendFeedback("Valid feedback."));
            } finally {
                releasePeer.countDown();
            }
            peer.await();
        }
    }

    @Test
    void reportsConnectionRefusal() throws Exception {
        int closedPort;
        try (var listener = (SSLServerSocket) serverContext.getServerSocketFactory().createServerSocket(0)) {
            closedPort = listener.getLocalPort();
        }
        var client = new SecureFeedbackClient(trustedContext, "localhost", closedPort, CLIENT_TIMEOUT_MILLIS);
        assertThrows(IOException.class, () -> client.sendFeedback("Valid feedback."));
    }

    @Test
    void rejectsIncorrectTruststorePasswordsAndCorruptFiles() throws Exception {
        char[] incorrectPassword = UUID.randomUUID().toString().toCharArray();
        try {
            assertThrows(IOException.class, () -> SecureFeedbackClient.createSslContext(trustedStore, incorrectPassword));
        } finally {
            Arrays.fill(incorrectPassword, '\0');
        }
        Path corrupt = certificateDirectory.resolve("corrupt-truststore.p12");
        Files.writeString(corrupt, "Not a PKCS12 store", StandardCharsets.UTF_8);
        assertThrows(IOException.class, () -> SecureFeedbackClient.createSslContext(corrupt, password));
    }

    @Test
    void rejectsAnEmptyTruststore() throws Exception {
        Path empty = certificateDirectory.resolve("empty-truststore.p12");
        KeyStore store = KeyStore.getInstance("PKCS12");
        store.load(null, null);
        try (OutputStream output = Files.newOutputStream(empty)) {
            store.store(output, password);
        }
        assertThrows(GeneralSecurityException.class, () -> SecureFeedbackClient.createSslContext(empty, password));
    }

    @Test
    void refusesToUseTheServersPrivateKeystoreAsAClientTruststore() {
        Path privateStore = certificateDirectory.resolve("feedback-server.p12");
        assertThrows(GeneralSecurityException.class,
                () -> SecureFeedbackClient.createSslContext(privateStore, password));
    }

    private static SecureFeedbackClient client(TlsPeer peer) {
        return new SecureFeedbackClient(trustedContext, "localhost", peer.port(), 5_000);
    }

    private static TlsPeer replyingPeer(byte[] response) throws IOException {
        return new TlsPeer("TLSv1.3", (socket, reader) -> {
            socket.startHandshake();
            reader.readLine();
            writeReply(socket, response);
        });
    }

    private static TlsPeer rejectingHandshakePeer() throws IOException {
        return new TlsPeer("TLSv1.2", (socket, reader) -> assertThrows(IOException.class, socket::startHandshake));
    }

    private static void writeReply(SSLSocket socket, byte[] response) throws IOException {
        socket.getOutputStream().write(response);
        socket.getOutputStream().flush();
    }

    @FunctionalInterface
    private interface PeerAction {
        void run(SSLSocket socket, BufferedReader reader) throws Exception;
    }

    /** A single real TLS peer; fixture failures are propagated through its Future. */
    private static final class TlsPeer implements AutoCloseable {
        private final SSLServerSocket listener;
        private final ExecutorService executor = Executors.newSingleThreadExecutor();
        private final Future<?> serving;

        private TlsPeer(String protocol, PeerAction action) throws IOException {
            this(serverContext, protocol, 5_000, action);
        }

        private TlsPeer(String protocol, int acceptTimeoutMillis, PeerAction action) throws IOException {
            this(serverContext, protocol, acceptTimeoutMillis, action);
        }

        private TlsPeer(SSLContext context, String protocol, PeerAction action) throws IOException {
            this(context, protocol, 5_000, action);
        }

        private TlsPeer(SSLContext context, String protocol, int acceptTimeoutMillis, PeerAction action) throws IOException {
            listener = (SSLServerSocket) context.getServerSocketFactory().createServerSocket(0);
            listener.setEnabledProtocols(new String[]{protocol});
            listener.setSoTimeout(acceptTimeoutMillis);
            serving = executor.submit(() -> {
                try (SSLSocket socket = (SSLSocket) listener.accept();
                     BufferedReader reader = new BufferedReader(
                             new InputStreamReader(socket.getInputStream(), StandardCharsets.UTF_8))) {
                    socket.setSoTimeout(5_000);
                    action.run(socket, reader);
                }
                return null;
            });
        }

        private int port() {
            return listener.getLocalPort();
        }

        private void await() throws Exception {
            serving.get(7, TimeUnit.SECONDS);
        }

        @Override
        public void close() throws Exception {
            try {
                listener.close();
                await();
            } finally {
                executor.shutdownNow();
                assertTrue(executor.awaitTermination(5, TimeUnit.SECONDS));
            }
        }
    }

    private static Path generateKeyStore(String alias) throws Exception {
        return generateKeyStore(alias, false);
    }

    private static Path generateKeyStore(String alias, boolean expired) throws Exception {
        Path keyStore = certificateDirectory.resolve(alias + ".p12");
        Path log = certificateDirectory.resolve(alias + "-keytool.log");
        String executable = System.getProperty("os.name").startsWith("Windows") ? "keytool.exe" : "keytool";
        List<String> command = new ArrayList<>(List.of(
                Path.of(System.getProperty("java.home"), "bin", executable).toString(),
                "-genkeypair", "-alias", alias, "-keyalg", "RSA", "-keysize", "2048", "-validity", expired ? "1" : "30",
                "-dname", "CN=localhost", "-ext", "SAN=dns:localhost", "-ext", "EKU=serverAuth",
                "-storetype", "PKCS12", "-keystore", keyStore.toString(),
                "-storepass:env", "CLASSPULSE_CLIENT_TEST_PASSWORD", "-keypass:env", "CLASSPULSE_CLIENT_TEST_PASSWORD"
        ));
        if (expired) {
            command.addAll(List.of("-startdate", "2020/01/01 00:00:00"));
        }
        ProcessBuilder builder = new ProcessBuilder(command).redirectErrorStream(true).redirectOutput(log.toFile());
        builder.environment().put("CLASSPULSE_CLIENT_TEST_PASSWORD", new String(password));
        Process process = builder.start();
        if (!process.waitFor(30, TimeUnit.SECONDS)) {
            process.destroyForcibly();
            assertTrue(process.waitFor(5, TimeUnit.SECONDS));
            throw new IOException("keytool timed out while creating test certificates");
        }
        assertEquals(0, process.exitValue(), () -> "keytool failed; see temporary log " + log);
        return keyStore;
    }

    private static Path exportTrustStore(Path source, String alias) throws Exception {
        KeyStore identity = KeyStore.getInstance("PKCS12");
        try (InputStream input = Files.newInputStream(source)) {
            identity.load(input, password);
        }
        KeyStore trust = KeyStore.getInstance("PKCS12");
        trust.load(null, null);
        trust.setCertificateEntry(alias, identity.getCertificate(alias));
        Path destination = certificateDirectory.resolve(alias + "-truststore.p12");
        try (OutputStream output = Files.newOutputStream(destination)) {
            trust.store(output, password);
        }
        return destination;
    }
}
