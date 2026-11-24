package com.classpulse.feedback;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;

import javax.net.ssl.SSLContext;
import javax.net.ssl.SSLHandshakeException;
import javax.net.ssl.SSLParameters;
import javax.net.ssl.SSLSocket;
import javax.net.ssl.TrustManagerFactory;
import java.io.BufferedReader;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.PrintStream;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.net.SocketException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.KeyStore;
import java.util.Arrays;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Integration tests use real TLS sockets, temporary keys, and normal PKIX validation. */
@Timeout(20)
class SecureFeedbackServerTest {

    private static final String OK = "OK: Feedback received securely.";
    private static final int CLIENT_TIMEOUT_MILLIS = 2_000;

    @TempDir
    static Path certificateDirectory;

    private static char[] password;
    private static Path serverKeyStore;
    private static SSLContext serverContext;
    private static SSLContext trustedClientContext;
    private static SSLContext untrustedClientContext;

    private final ByteArrayOutputStream output = new ByteArrayOutputStream();
    private final ByteArrayOutputStream errors = new ByteArrayOutputStream();
    private PrintStream outputStream;
    private PrintStream errorStream;
    private SecureFeedbackServer server;
    private ExecutorService executor;
    private Future<?> serving;

    @BeforeAll
    static void createCertificates() throws Exception {
        password = UUID.randomUUID().toString().toCharArray();
        serverKeyStore = generateKeyStore("feedback-server");
        Path unrelatedKeyStore = generateKeyStore("unrelated-server");
        serverContext = SecureFeedbackServer.createSslContext(serverKeyStore, password);
        trustedClientContext = clientContextTrusting(serverKeyStore, "feedback-server");
        untrustedClientContext = clientContextTrusting(unrelatedKeyStore, "unrelated-server");
    }

    @AfterAll
    static void clearPassword() {
        if (password != null) {
            Arrays.fill(password, '\0');
        }
    }

    @BeforeEach
    void startServer() throws Exception {
        CountDownLatch started = new CountDownLatch(1);
        outputStream = new PrintStream(output, true, StandardCharsets.UTF_8) {
            @Override
            public void println(String line) {
                super.println(line);
                if (line.startsWith("ClassPulse secure feedback server listening")) {
                    started.countDown();
                }
            }
        };
        errorStream = new PrintStream(errors, true, StandardCharsets.UTF_8);
        server = new SecureFeedbackServer(
                serverContext, 0, CLIENT_TIMEOUT_MILLIS, outputStream, errorStream
        );
        executor = Executors.newSingleThreadExecutor();
        serving = executor.submit(() -> {
            server.serve();
            return null;
        });
        assertTrue(started.await(5, TimeUnit.SECONDS), "Server must enter its accept loop");
    }

    @AfterEach
    void stopServer() throws Exception {
        try {
            if (server != null) {
                server.close();
            }
            if (serving != null) {
                serving.get(5, TimeUnit.SECONDS);
            }
        } finally {
            if (executor != null) {
                executor.shutdownNow();
                assertTrue(executor.awaitTermination(5, TimeUnit.SECONDS));
            }
            if (outputStream != null) {
                outputStream.close();
            }
            if (errorStream != null) {
                errorStream.close();
            }
        }
    }

    @ParameterizedTest
    @ValueSource(strings = {"TLSv1.2", "TLSv1.3"})
    void receivesUtf8FeedbackThroughVerifiedTls(String protocol) throws Exception {
        String feedback = "The lesson was clear. \u0dc3\u0dca\u0dad\u0dd4\u0dad\u0dd2\u0dba\u0dd2!";
        try (SSLSocket client = connect(trustedClientContext, "localhost", protocol)) {
            assertEquals(protocol, client.getSession().getProtocol());
            assertFalse(client.getSession().getCipherSuite().contains("NULL"));
            assertNotNull(client.getSession().getPeerCertificates()[0]);
            assertEquals(OK, exchange(client, (feedback + "\n").getBytes(StandardCharsets.UTF_8)));
        }
        assertTrue(output.toString(StandardCharsets.UTF_8).contains(feedback));
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "   \t  "})
    void rejectsEmptyFeedback(String feedback) throws Exception {
        assertEquals("ERROR: Feedback cannot be empty.", send(feedback + "\n"));
        assertHealthy();
    }

    @Test
    void acceptsCrLfAndTheExactByteLimit() throws Exception {
        String feedback = "x".repeat(SecureFeedbackServer.MAX_FEEDBACK_BYTES);
        assertEquals(OK, send(feedback + "\r\n"));
        assertTrue(output.toString(StandardCharsets.UTF_8).contains(feedback));
    }

    @Test
    void rejectsFeedbackThatExceedsTheUtf8ByteLimit() throws Exception {
        // These two-byte characters exceed the byte limit despite having fewer characters.
        String feedback = "\u00e9".repeat(SecureFeedbackServer.MAX_FEEDBACK_BYTES / 2 + 1);
        assertEquals("ERROR: Feedback exceeds 4096 UTF-8 bytes.", send(feedback + "\n"));
        assertFalse(output.toString(StandardCharsets.UTF_8).contains(feedback));
        assertHealthy();
    }

    static Stream<byte[]> invalidFeedback() {
        return Stream.of(
                new byte[]{(byte) 0xc3, (byte) 0x28, '\n'},
                "Hidden\u001b[31mcolor\n".getBytes(StandardCharsets.UTF_8),
                "Hidden\u0000character\n".getBytes(StandardCharsets.UTF_8),
                "Unexpected\rcarriage return\n".getBytes(StandardCharsets.UTF_8)
        );
    }

    @ParameterizedTest
    @MethodSource("invalidFeedback")
    void rejectsMalformedUtf8AndControlCharacters(byte[] feedback) throws Exception {
        try (SSLSocket client = connect(trustedClientContext, "localhost", "TLSv1.3")) {
            assertEquals("ERROR: Feedback must be a valid UTF-8 line.", exchange(client, feedback));
        }
        assertHealthy();
    }

    @Test
    void rejectsAnUnterminatedLine() throws Exception {
        try (SSLSocket client = connect(trustedClientContext, "localhost", "TLSv1.3")) {
            client.getOutputStream().write("No newline".getBytes(StandardCharsets.UTF_8));
            client.getOutputStream().flush();
            client.shutdownOutput();
            try (BufferedReader response = reader(client)) {
                assertEquals("ERROR: Feedback must be a valid UTF-8 line.", response.readLine());
            }
        }
        assertHealthy();
    }

    @Test
    void clientRejectsAnUntrustedServerCertificateAndServerRecovers() throws Exception {
        assertThrows(SSLHandshakeException.class,
                () -> connect(untrustedClientContext, "localhost", "TLSv1.2"));
        assertHealthy();
    }

    @Test
    void clientRejectsTheWrongHostnameAndServerRecovers() throws Exception {
        assertThrows(SSLHandshakeException.class,
                () -> connect(trustedClientContext, "wrong.classpulse.invalid", "TLSv1.2"));
        assertHealthy();
    }

    @Test
    void plaintextIsRejectedAndTheNextTlsClientSucceeds() throws Exception {
        try (Socket client = tcpConnection()) {
            client.getOutputStream().write("This is ordinary TCP, not TLS.\n".getBytes(StandardCharsets.UTF_8));
            client.getOutputStream().flush();
            awaitDisconnect(client);
        }
        assertHealthy();
        assertFalse(errors.toString(StandardCharsets.UTF_8).isBlank());
    }

    @Test
    void anAbruptDisconnectDoesNotTerminateTheServer() throws Exception {
        try (Socket client = tcpConnection()) {
            client.setSoLinger(true, 0);
        }
        assertHealthy();
    }

    @Test
    void aClientThatNeverStartsTlsTimesOutAndServerRecovers() throws Exception {
        try (Socket client = tcpConnection()) {
            awaitDisconnect(client);
        }
        assertHealthy();
        assertFalse(errors.toString(StandardCharsets.UTF_8).isBlank());
    }

    @Test
    void aTlsClientThatNeverSendsFeedbackTimesOutAndServerRecovers() throws Exception {
        try (SSLSocket client = connect(trustedClientContext, "localhost", "TLSv1.3")) {
            awaitDisconnect(client);
        }
        assertHealthy();
        assertFalse(errors.toString(StandardCharsets.UTF_8).isBlank());
    }

    @Test
    void closeUnblocksAcceptAndReleasesTheListeningPort() throws Exception {
        int port = server.getPort();
        server.close();
        serving.get(5, TimeUnit.SECONDS);
        // A new listener can bind the same port immediately after shutdown.
        try (SecureFeedbackServer replacement = new SecureFeedbackServer(serverContext, port)) {
            assertEquals(port, replacement.getPort());
        }
    }

    @Test
    void closeUnblocksAnActiveClientAndReleasesItsSocket() throws Exception {
        try (SSLSocket client = connect(trustedClientContext, "localhost", "TLSv1.3")) {
            server.close();
            serving.get(5, TimeUnit.SECONDS);
            awaitDisconnect(client);
        }
    }

    @Test
    void incorrectKeystorePasswordsFailBeforeAListenerIsCreated() {
        char[] incorrectPassword = UUID.randomUUID().toString().toCharArray();
        try {
            assertThrows(IOException.class,
                    () -> SecureFeedbackServer.createSslContext(serverKeyStore, incorrectPassword));
        } finally {
            Arrays.fill(incorrectPassword, '\0');
        }
    }

    @Test
    void corruptKeystoresAreRejected() throws Exception {
        Path corruptKeyStore = certificateDirectory.resolve("corrupt.p12");
        Files.writeString(corruptKeyStore, "Not a PKCS12 keystore", StandardCharsets.UTF_8);
        assertThrows(IOException.class,
                () -> SecureFeedbackServer.createSslContext(corruptKeyStore, password));
    }

    private void assertHealthy() throws Exception {
        assertEquals(OK, send("Feedback after the previous connection.\n"));
        assertFalse(serving.isDone(), "A failed client must not stop the listener");
    }

    private String send(String feedback) throws Exception {
        try (SSLSocket client = connect(trustedClientContext, "localhost", "TLSv1.3")) {
            return exchange(client, feedback.getBytes(StandardCharsets.UTF_8));
        }
    }

    private String exchange(SSLSocket client, byte[] feedback) throws IOException {
        client.getOutputStream().write(feedback);
        client.getOutputStream().flush();
        try (BufferedReader response = reader(client)) {
            String line = response.readLine();
            assertNull(response.readLine(), "The server closes after one response");
            return line;
        }
    }

    private static BufferedReader reader(SSLSocket client) throws IOException {
        return new BufferedReader(new InputStreamReader(client.getInputStream(), StandardCharsets.UTF_8));
    }

    private Socket tcpConnection() throws IOException {
        Socket socket = new Socket();
        try {
            socket.connect(new InetSocketAddress("127.0.0.1", server.getPort()), 5_000);
            socket.setSoTimeout(5_000);
            return socket;
        } catch (IOException e) {
            socket.close();
            throw e;
        }
    }

    private SSLSocket connect(SSLContext context, String hostname, String protocol) throws IOException {
        // Layering preserves a chosen peer hostname while connecting only to local test sockets.
        Socket transport = tcpConnection();
        SSLSocket client = null;
        try {
            client = (SSLSocket) context.getSocketFactory()
                    .createSocket(transport, hostname, server.getPort(), true);
            client.setSoTimeout(5_000);
            client.setEnabledProtocols(new String[]{protocol});
            SSLParameters parameters = client.getSSLParameters();
            parameters.setEndpointIdentificationAlgorithm("HTTPS");
            client.setSSLParameters(parameters);
            client.startHandshake();
            return client;
        } catch (IOException | RuntimeException e) {
            if (client != null) {
                client.close();
            } else {
                transport.close();
            }
            throw e;
        }
    }

    private static void awaitDisconnect(Socket client) throws IOException {
        try {
            while (client.getInputStream().read() != -1) {
                // A failed TLS handshake may send an alert before closing the connection.
            }
        } catch (SocketException e) {
            // A reset is also a valid way to reject an invalid or timed-out connection.
        }
    }

    private static Path generateKeyStore(String alias) throws Exception {
        Path keyStore = certificateDirectory.resolve(alias + ".p12");
        Path log = certificateDirectory.resolve(alias + "-keytool.log");
        String executable = System.getProperty("os.name").startsWith("Windows") ? "keytool.exe" : "keytool";
        Path keytool = Path.of(System.getProperty("java.home"), "bin", executable);
        List<String> command = List.of(
                keytool.toString(), "-genkeypair", "-alias", alias,
                "-keyalg", "RSA", "-keysize", "2048", "-validity", "30",
                "-dname", "CN=localhost", "-ext", "SAN=dns:localhost,ip:127.0.0.1",
                "-ext", "EKU=serverAuth", "-storetype", "PKCS12",
                "-keystore", keyStore.toString(), "-storepass:env", "CLASSPULSE_TEST_TLS_PASSWORD",
                "-keypass:env", "CLASSPULSE_TEST_TLS_PASSWORD", "-noprompt"
        );
        ProcessBuilder builder = new ProcessBuilder(command).redirectErrorStream(true).redirectOutput(log.toFile());
        builder.environment().put("CLASSPULSE_TEST_TLS_PASSWORD", new String(password));
        Process process = builder.start();
        if (!process.waitFor(30, TimeUnit.SECONDS)) {
            process.destroyForcibly();
            assertTrue(process.waitFor(5, TimeUnit.SECONDS), "Timed-out keytool process must terminate");
            throw new IOException("keytool timed out while creating temporary test certificates");
        }
        assertEquals(0, process.exitValue(), () -> "keytool failed; see temporary log " + log);
        return keyStore;
    }

    private static SSLContext clientContextTrusting(Path certificateStore, String alias) throws Exception {
        KeyStore keys = KeyStore.getInstance("PKCS12");
        try (InputStream input = Files.newInputStream(certificateStore)) {
            keys.load(input, password);
        }
        KeyStore trustStore = KeyStore.getInstance("PKCS12");
        trustStore.load(null, null);
        trustStore.setCertificateEntry(alias, keys.getCertificate(alias));
        TrustManagerFactory trustManagers = TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm());
        trustManagers.init(trustStore);
        SSLContext context = SSLContext.getInstance("TLS");
        context.init(null, trustManagers.getTrustManagers(), null);
        return context;
    }
}
