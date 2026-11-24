package com.classpulse.feedback;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

import javax.net.ssl.SSLContext;
import javax.net.ssl.SSLHandshakeException;
import javax.swing.SwingUtilities;
import java.beans.PropertyChangeListener;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.PrintStream;
import java.net.ConnectException;
import java.net.SocketTimeoutException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.KeyStore;
import java.util.Arrays;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Predicate;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Headless-compatible Swing tests, including the complete verified TLS feedback workflow. */
@Timeout(30)
class SecureFeedbackUITest {

    private static final String OK = "OK: Feedback received securely.";
    private static final String PRIVATE_DETAIL = "private-diagnostic-detail";

    @TempDir
    static Path certificateDirectory;

    private static char[] password;
    private static SSLContext serverContext;
    private static SSLContext trustedContext;
    private static SSLContext untrustedContext;

    @BeforeAll
    static void createCertificates() throws Exception {
        password = UUID.randomUUID().toString().toCharArray();
        Path identity = generateKeyStore("feedback-server");
        Path unrelated = generateKeyStore("unrelated-server");
        serverContext = SecureFeedbackServer.createSslContext(identity, password);
        trustedContext = SecureFeedbackClient.createSslContext(exportTrustStore(identity, "feedback-server"), password);
        untrustedContext = SecureFeedbackClient.createSslContext(exportTrustStore(unrelated, "unrelated-server"), password);
    }

    @AfterAll
    static void clearPassword() {
        if (password != null) {
            Arrays.fill(password, '\0');
        }
    }

    static Stream<String> invalidFeedback() {
        return Stream.of("", "Two\nlines", "\ud800", "\u00e9".repeat(2049));
    }

    @ParameterizedTest
    @MethodSource("invalidFeedback")
    void invalidFeedbackIsRejectedBeforeCallingTheSender(String feedback) throws Exception {
        AtomicInteger submissions = new AtomicInteger();
        SecureFeedbackUI panel = panel((host, port, text) -> {
            submissions.incrementAndGet();
            return successfulResult();
        });
        edt(() -> {
            panel.feedbackArea().setText(feedback);
            panel.sendButton().doClick();
            assertFalse(panel.isSending());
            assertFalse(panel.statusLabel().getText().isBlank());
            assertFalse(panel.statusLabel().getText().equals(OK));
            assertEquals(feedback, panel.feedbackArea().getText());
        });
        assertEquals(0, submissions.get());
    }

    static Stream<Arguments> invalidEndpoints() {
        return Stream.of(Arguments.of("bad host", "5005"),
                Arguments.of("localhost", "not-a-port"), Arguments.of("localhost", "0"));
    }

    @ParameterizedTest
    @MethodSource("invalidEndpoints")
    void invalidEndpointsAreRejectedWithoutStartingNetworkWork(String hostValue, String portValue) throws Exception {
        AtomicInteger submissions = new AtomicInteger();
        SecureFeedbackUI panel = panel((host, port, text) -> {
            submissions.incrementAndGet();
            return successfulResult();
        });
        edt(() -> {
            panel.hostField().setText(hostValue);
            panel.portField().setText(portValue);
            panel.feedbackArea().setText("A valid feedback message.");
            panel.sendButton().doClick();
            assertFalse(panel.isSending());
            assertFalse(panel.statusLabel().getText().equals(OK));
        });
        assertEquals(0, submissions.get());
    }

    @Test
    void sendingRunsOffTheEdtKeepsItResponsiveAndPreventsDuplicateSubmissions() throws Exception {
        CountDownLatch entered = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        AtomicBoolean senderOnEdt = new AtomicBoolean(true);
        AtomicInteger submissions = new AtomicInteger();
        SecureFeedbackUI panel = panel((host, port, text) -> {
            senderOnEdt.set(SwingUtilities.isEventDispatchThread());
            submissions.incrementAndGet();
            assertEquals("localhost", host);
            assertEquals(5005, port);
            assertEquals("Please explain the handshake.", text);
            entered.countDown();
            assertTrue(release.await(10, TimeUnit.SECONDS));
            return successfulResult();
        });
        StatusChange completion = watchStatus(panel, OK::equals);
        try {
            edt(() -> {
                panel.feedbackArea().setText("Please explain the handshake.");
                panel.sendButton().doClick();
            });
            assertTrue(entered.await(5, TimeUnit.SECONDS));
            assertFalse(senderOnEdt.get(), "TLS work must never execute on the Swing event thread");
            CountDownLatch edtResponsive = new CountDownLatch(1);
            SwingUtilities.invokeLater(edtResponsive::countDown);
            assertTrue(edtResponsive.await(5, TimeUnit.SECONDS), "The UI must remain responsive while sending");
            edt(() -> {
                assertTrue(panel.isSending());
                assertFalse(panel.sendButton().isEnabled());
                assertFalse(panel.clearButton().isEnabled());
                assertFalse(panel.hostField().isEnabled());
                assertFalse(panel.portField().isEnabled());
                assertTrue(!panel.feedbackArea().isEnabled() || !panel.feedbackArea().isEditable());
                panel.sendButton().doClick();
                assertEquals("Please explain the handshake.", panel.feedbackArea().getText());
            });
            assertEquals(1, submissions.get());
        } finally {
            release.countDown();
        }
        completion.await();
        edt(() -> {
            assertEquals(OK, panel.statusLabel().getText());
            assertEquals("", panel.feedbackArea().getText());
            assertFalse(panel.isSending());
            assertTrue(panel.sendButton().isEnabled());
        });
        assertTrue(completion.changedOnEdt.get(), "Completion must update Swing components on the EDT");
    }

    @Test
    void explicitServerRejectionRetainsTheMessageAndDoesNotClaimSuccess() throws Exception {
        String rejection = "ERROR: Feedback cannot be empty.";
        SecureFeedbackUI panel = panel((host, port, text) ->
                new SecureFeedbackClient.FeedbackResult(rejection, "TLSv1.3", "TLS_AES_256_GCM_SHA384"));
        StatusChange completion = watchStatus(panel, rejection::equals);
        edt(() -> {
            panel.feedbackArea().setText("A message rejected by the server.");
            panel.sendButton().doClick();
        });
        completion.await();
        edt(() -> {
            assertEquals(rejection, panel.statusLabel().getText());
            assertEquals("A message rejected by the server.", panel.feedbackArea().getText());
            assertTrue(panel.sendButton().isEnabled());
            assertFalse(panel.isSending());
        });
    }

    static Stream<Exception> connectionFailures() {
        return Stream.of(new SSLHandshakeException(PRIVATE_DETAIL), new ConnectException(PRIVATE_DETAIL),
                new SocketTimeoutException(PRIVATE_DETAIL), new IOException(PRIVATE_DETAIL));
    }

    @ParameterizedTest
    @MethodSource("connectionFailures")
    void connectionFailuresAreDisplayedSafelyWithoutDiscardingOrAutomaticallyRetrying(Exception failure)
            throws Exception {
        AtomicInteger submissions = new AtomicInteger();
        SecureFeedbackUI panel = panel((host, port, text) -> {
            submissions.incrementAndGet();
            throw failure;
        });
        Predicate<String> expected = text -> {
            String normalized = text.toLowerCase();
            return failure instanceof SSLHandshakeException ? normalized.contains("certificate")
                    : failure instanceof ConnectException ? normalized.contains("cannot connect")
                    : normalized.contains("unknown");
        };
        StatusChange completion = watchStatus(panel, expected);
        edt(() -> {
            panel.feedbackArea().setText("Keep my message after a failed send.");
            panel.sendButton().doClick();
        });
        completion.await();
        edt(() -> {
            assertFalse(panel.statusLabel().getText().contains(PRIVATE_DETAIL));
            assertFalse(panel.statusLabel().getText().equals(OK));
            assertEquals("Keep my message after a failed send.", panel.feedbackArea().getText());
            assertTrue(panel.sendButton().isEnabled());
            assertFalse(panel.isSending());
        });
        assertEquals(1, submissions.get(), "Failures must not trigger automatic duplicate submissions");
    }

    @Test
    void buttonToVerifiedTlsClientToServerToVisibleConfirmationWorksWithUtf8() throws Exception {
        String feedback = "The TLS explanation helped. \u0dc3\u0dca\u0dad\u0dd4\u0dad\u0dd2\u0dba\u0dd2!";
        try (RunningServer running = new RunningServer()) {
            AtomicBoolean senderOnEdt = new AtomicBoolean(true);
            SecureFeedbackUI panel = panel((host, port, text) -> {
                senderOnEdt.set(SwingUtilities.isEventDispatchThread());
                return new SecureFeedbackClient(trustedContext, host, port).sendFeedback(text);
            });
            StatusChange completion = watchStatus(panel, OK::equals);
            edt(() -> {
                panel.portField().setText(Integer.toString(running.port()));
                panel.feedbackArea().setText(feedback);
                panel.sendButton().doClick();
            });
            completion.await();
            assertFalse(senderOnEdt.get());
            assertTrue(running.output.toString(StandardCharsets.UTF_8).contains("Private feedback: " + feedback));
            edt(() -> {
                assertEquals(OK, panel.statusLabel().getText());
                assertTrue(panel.connectionLabel().getText().startsWith("Verified TLSv1."));
                assertFalse(panel.connectionLabel().getText().contains("NULL"));
                assertEquals("", panel.feedbackArea().getText());
                assertTrue(panel.sendButton().isEnabled());
                panel.feedbackArea().setText("Unsent draft");
                panel.clearButton().doClick();
                assertEquals("", panel.feedbackArea().getText());
            });
            assertTrue(completion.changedOnEdt.get());
        }
    }

    @Test
    void untrustedCertificateProducesAnErrorInTheUiWithoutDeliveringFeedback() throws Exception {
        verifyRealTlsRejection(untrustedContext, "localhost");
    }

    @Test
    void hostnameMismatchProducesAnErrorInTheUiWithoutDeliveringFeedback() throws Exception {
        // The temporary server certificate is deliberately valid only for DNS:localhost.
        verifyRealTlsRejection(trustedContext, "127.0.0.1");
    }

    private static void verifyRealTlsRejection(SSLContext clientContext, String hostname) throws Exception {
        String feedback = "This feedback must not reach an unverified peer.";
        try (RunningServer running = new RunningServer()) {
            SecureFeedbackUI panel = panel((host, port, text) ->
                    new SecureFeedbackClient(clientContext, host, port).sendFeedback(text));
            StatusChange completion = watchStatus(panel, text -> text.toLowerCase().contains("certificate"));
            edt(() -> {
                panel.hostField().setText(hostname);
                panel.portField().setText(Integer.toString(running.port()));
                panel.feedbackArea().setText(feedback);
                panel.sendButton().doClick();
            });
            completion.await();
            assertFalse(running.output.toString(StandardCharsets.UTF_8).contains(feedback));
            edt(() -> {
                assertEquals(feedback, panel.feedbackArea().getText());
                assertFalse(panel.statusLabel().getText().equals(OK));
                assertTrue(panel.sendButton().isEnabled());
            });
        }
    }

    private static SecureFeedbackUI panel(SecureFeedbackUI.FeedbackSender sender) throws Exception {
        return readEdt(() -> new SecureFeedbackUI(sender));
    }

    private static SecureFeedbackClient.FeedbackResult successfulResult() {
        return new SecureFeedbackClient.FeedbackResult(OK, "TLSv1.3", "TLS_AES_256_GCM_SHA384");
    }

    private static void edt(Runnable action) throws Exception {
        if (SwingUtilities.isEventDispatchThread()) {
            action.run();
        } else {
            SwingUtilities.invokeAndWait(action);
        }
    }

    private static <T> T readEdt(Callable<T> action) throws Exception {
        FutureTask<T> task = new FutureTask<>(action);
        edt(task);
        return task.get(5, TimeUnit.SECONDS);
    }

    private static StatusChange watchStatus(SecureFeedbackUI panel, Predicate<String> expected) throws Exception {
        StatusChange change = new StatusChange(panel, expected);
        edt(() -> panel.statusLabel().addPropertyChangeListener("text", change.listener));
        return change;
    }

    private static final class StatusChange {
        private final SecureFeedbackUI panel;
        private final CountDownLatch completed = new CountDownLatch(1);
        private final AtomicBoolean changedOnEdt = new AtomicBoolean();
        private final PropertyChangeListener listener;

        private StatusChange(SecureFeedbackUI panel, Predicate<String> expected) {
            this.panel = panel;
            listener = event -> {
                if (expected.test(String.valueOf(event.getNewValue()))) {
                    changedOnEdt.set(SwingUtilities.isEventDispatchThread());
                    completed.countDown();
                }
            };
        }

        private void await() throws Exception {
            try {
                assertTrue(completed.await(10, TimeUnit.SECONDS),
                        () -> "Expected UI status was not displayed; last status: " + statusText());
            } finally {
                edt(() -> panel.statusLabel().removePropertyChangeListener("text", listener));
            }
            edt(() -> { }); // Wait until the entire completion handler has finished.
        }

        private String statusText() {
            try {
                return readEdt(() -> panel.statusLabel().getText());
            } catch (Exception exception) {
                return "<event thread unavailable>";
            }
        }
    }

    private static final class RunningServer implements AutoCloseable {
        private final ByteArrayOutputStream output = new ByteArrayOutputStream();
        private final ExecutorService executor = Executors.newSingleThreadExecutor();
        private final PrintStream printed;
        private final SecureFeedbackServer server;
        private final Future<?> serving;

        private RunningServer() throws Exception {
            CountDownLatch started = new CountDownLatch(1);
            printed = new PrintStream(output, true, StandardCharsets.UTF_8) {
                @Override
                public void println(String line) {
                    super.println(line);
                    if (line.startsWith("ClassPulse secure feedback server listening")) {
                        started.countDown();
                    }
                }
            };
            server = new SecureFeedbackServer(serverContext, 0, 5_000, printed, printed);
            serving = executor.submit(() -> {
                server.serve();
                return null;
            });
            assertTrue(started.await(5, TimeUnit.SECONDS));
        }

        private int port() {
            return server.getPort();
        }

        @Override
        public void close() throws Exception {
            try {
                server.close();
                serving.get(5, TimeUnit.SECONDS);
            } finally {
                executor.shutdownNow();
                assertTrue(executor.awaitTermination(5, TimeUnit.SECONDS));
                printed.close();
            }
        }
    }

    private static Path generateKeyStore(String alias) throws Exception {
        Path store = certificateDirectory.resolve(alias + ".p12");
        Path log = certificateDirectory.resolve(alias + "-keytool.log");
        String executable = System.getProperty("os.name").startsWith("Windows") ? "keytool.exe" : "keytool";
        List<String> command = List.of(
                Path.of(System.getProperty("java.home"), "bin", executable).toString(),
                "-genkeypair", "-alias", alias, "-keyalg", "RSA", "-keysize", "2048", "-validity", "30",
                "-dname", "CN=localhost", "-ext", "SAN=dns:localhost", "-ext", "EKU=serverAuth",
                "-storetype", "PKCS12", "-keystore", store.toString(),
                "-storepass:env", "CLASSPULSE_UI_TEST_PASSWORD", "-keypass:env", "CLASSPULSE_UI_TEST_PASSWORD"
        );
        ProcessBuilder builder = new ProcessBuilder(command).redirectErrorStream(true).redirectOutput(log.toFile());
        builder.environment().put("CLASSPULSE_UI_TEST_PASSWORD", new String(password));
        Process process = builder.start();
        if (!process.waitFor(30, TimeUnit.SECONDS)) {
            process.destroyForcibly();
            assertTrue(process.waitFor(5, TimeUnit.SECONDS));
            throw new IOException("keytool timed out creating temporary UI test certificates");
        }
        assertEquals(0, process.exitValue(), () -> "keytool failed; see temporary log " + log);
        return store;
    }

    private static Path exportTrustStore(Path identityPath, String alias) throws Exception {
        KeyStore identity = KeyStore.getInstance("PKCS12");
        try (InputStream input = Files.newInputStream(identityPath)) {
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
