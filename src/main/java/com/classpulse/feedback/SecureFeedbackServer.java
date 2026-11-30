package com.classpulse.feedback;

import javax.net.ssl.KeyManagerFactory;
import javax.net.ssl.SSLContext;
import javax.net.ssl.SSLException;
import javax.net.ssl.SSLServerSocket;
import javax.net.ssl.SSLSocket;
import java.io.BufferedInputStream;
import java.io.BufferedWriter;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStreamWriter;
import java.io.PrintStream;
import java.net.InetSocketAddress;
import java.net.SocketException;
import java.net.SocketTimeoutException;
import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.GeneralSecurityException;
import java.security.KeyStore;
import java.security.KeyStoreException;
import java.util.Arrays;
import java.util.Objects;
import java.util.concurrent.TimeUnit;

/**
 * Independently runnable JSSE server: one UTF-8 feedback line and one reply per
 * TLS connection. Clients must trust the server certificate and verify its host.
 */
public final class SecureFeedbackServer implements AutoCloseable {

    public static final int DEFAULT_PORT = 5005;
    public static final int MAX_FEEDBACK_BYTES = 4096;
    public static final int DEFAULT_CLIENT_TIMEOUT_MILLIS = 10_000;

    private static final String OK = "OK: Feedback received securely.";
    private static final String EMPTY = "ERROR: Feedback cannot be empty.";
    private static final String INVALID = "ERROR: Feedback must be a valid UTF-8 line.";
    private static final String TOO_LONG = "ERROR: Feedback exceeds 4096 UTF-8 bytes.";

    private final SSLServerSocket serverSocket;
    private final int clientTimeoutMillis;
    private final PrintStream output;
    private final PrintStream errors;
    private final Object lifecycleLock = new Object();
    private volatile boolean closed;
    private boolean serving;
    private SSLSocket activeClient;

    /** Binds a TLS listener; pass port zero to request an ephemeral test port. */
    public SecureFeedbackServer(SSLContext context, int port) throws IOException {
        this(context, port, DEFAULT_CLIENT_TIMEOUT_MILLIS, System.out, System.err);
    }

    SecureFeedbackServer(SSLContext context, int port, int clientTimeoutMillis,
                         PrintStream output, PrintStream errors) throws IOException {
        Objects.requireNonNull(context, "TLS context is required.");
        this.output = Objects.requireNonNull(output, "Output stream is required.");
        this.errors = Objects.requireNonNull(errors, "Error stream is required.");
        if (port < 0 || port > 65535 || clientTimeoutMillis <= 0) {
            throw new IllegalArgumentException("Use port 0-65535 and a positive client timeout.");
        }
        this.clientTimeoutMillis = clientTimeoutMillis;
        SSLServerSocket listener = (SSLServerSocket) context.getServerSocketFactory().createServerSocket();
        try {
            listener.setEnabledProtocols(new String[]{"TLSv1.3", "TLSv1.2"});
            listener.setNeedClientAuth(false);
            listener.bind(new InetSocketAddress(port));
            serverSocket = listener;
        } catch (IOException | RuntimeException exception) {
            try {
                listener.close();
            } catch (IOException closeException) {
                exception.addSuppressed(closeException);
            }
            throw exception;
        }
    }

    /** Loads a PKCS12 identity. The same password protects the store and key. */
    public static SSLContext createSslContext(Path keyStorePath, char[] password)
            throws IOException, GeneralSecurityException {
        Objects.requireNonNull(keyStorePath, "Keystore path is required.");
        Objects.requireNonNull(password, "Keystore password is required.");
        KeyStore keyStore = KeyStore.getInstance("PKCS12");
        try (InputStream input = Files.newInputStream(keyStorePath)) {
            keyStore.load(input, password);
        }
        boolean hasIdentity = false;
        var aliases = keyStore.aliases();
        while (aliases.hasMoreElements()) {
            String alias = aliases.nextElement();
            if (keyStore.entryInstanceOf(alias, KeyStore.PrivateKeyEntry.class)
                    && keyStore.getCertificateChain(alias) != null) {
                hasIdentity = true;
                break;
            }
        }
        if (!hasIdentity) {
            throw new KeyStoreException("PKCS12 keystore must contain a private key and certificate chain.");
        }
        KeyManagerFactory keyManagers = KeyManagerFactory.getInstance(KeyManagerFactory.getDefaultAlgorithm());
        keyManagers.init(keyStore, password);
        SSLContext context = SSLContext.getInstance("TLS");
        context.init(keyManagers.getKeyManagers(), null, null);
        return context;
    }

    public int getPort() {
        return serverSocket.getLocalPort();
    }

    /**
     * Accepts clients sequentially until closed. A bad client is isolated from
     * the accept loop; a failed listener is reported to the caller.
     */
    public void serve() throws IOException {
        synchronized (lifecycleLock) {
            if (closed || serving) {
                throw new IllegalStateException("The server must be open and can be served only once.");
            }
            serving = true;
        }
        output.println("ClassPulse secure feedback server listening on TLS/TCP port " + getPort());
        output.println("Enabled protocols: TLSv1.3, TLSv1.2");
        try {
            while (!closed) {
                SSLSocket client;
                try {
                    client = (SSLSocket) serverSocket.accept();
                } catch (SocketException exception) {
                    if (closed) {
                        break;
                    }
                    throw exception;
                }
                synchronized (lifecycleLock) {
                    if (closed) {
                        client.close();
                        break;
                    }
                    activeClient = client;
                }
                try {
                    handleClient(client);
                } finally {
                    synchronized (lifecycleLock) {
                        activeClient = null;
                    }
                }
            }
        } finally {
            close();
        }
    }

    private void handleClient(SSLSocket client) {
        try (client) {
            client.setSoTimeout(clientTimeoutMillis);
            client.startHandshake();
            output.println("TLS connection established: " + client.getSession().getProtocol()
                    + " / " + client.getSession().getCipherSuite());
            try (InputStream input = new BufferedInputStream(client.getInputStream());
                 BufferedWriter writer = new BufferedWriter(
                         new OutputStreamWriter(client.getOutputStream(), StandardCharsets.UTF_8))) {
                String response;
                try {
                    String feedback = readFeedback(client, input);
                    if (feedback.isBlank()) {
                        response = EMPTY;
                    } else {
                        output.println("Private feedback: " + feedback);
                        response = OK;
                    }
                } catch (InvalidFeedbackException exception) {
                    response = exception.getMessage();
                }
                writer.write(response);
                writer.write('\n');
                writer.flush();
            }
        } catch (SocketTimeoutException exception) {
            reportClientError("Client timed out during TLS handshake or feedback read.");
        } catch (SSLException exception) {
            reportClientError("TLS connection failed (" + exception.getClass().getSimpleName() + ").");
        } catch (IOException exception) {
            reportClientError("Client connection failed (" + exception.getClass().getSimpleName() + ").");
        }
    }

    /** Bounds bytes before decoding, and bounds total line-read time as well as idle time. */
    private String readFeedback(SSLSocket client, InputStream input) throws IOException, InvalidFeedbackException {
        long deadline = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(clientTimeoutMillis);
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        while (true) {
            long remaining = deadline - System.nanoTime();
            if (remaining <= 0) {
                throw new SocketTimeoutException("Feedback deadline exceeded.");
            }
            client.setSoTimeout((int) Math.max(1, TimeUnit.NANOSECONDS.toMillis(remaining)));
            int next = input.read();
            if (next == -1) {
                throw new InvalidFeedbackException(INVALID);
            }
            if (next == '\n') {
                break;
            }
            // One additional byte permits a CRLF terminator after a maximum-size line.
            if (bytes.size() == MAX_FEEDBACK_BYTES + 1) {
                throw new InvalidFeedbackException(TOO_LONG);
            }
            bytes.write(next);
        }
        byte[] encoded = bytes.toByteArray();
        int length = encoded.length;
        if (length > 0 && encoded[length - 1] == '\r') {
            length--;
        }
        if (length > MAX_FEEDBACK_BYTES) {
            throw new InvalidFeedbackException(TOO_LONG);
        }
        String feedback;
        try {
            feedback = StandardCharsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(encoded, 0, length)).toString();
        } catch (CharacterCodingException exception) {
            throw new InvalidFeedbackException(INVALID);
        }
        // Reject terminal control sequences and embedded line separators; allow normal tabs.
        if (feedback.codePoints().anyMatch(value -> (Character.isISOControl(value) && value != '\t')
                || value == 0x2028 || value == 0x2029)) {
            throw new InvalidFeedbackException(INVALID);
        }
        return feedback;
    }

    private void reportClientError(String message) {
        if (!closed) {
            errors.println(message + " Waiting for the next client.");
        }
    }

    /** Unblocks both accept() and an active client's handshake/read. Safe to call repeatedly. */
    @Override
    public void close() throws IOException {
        synchronized (lifecycleLock) {
            closed = true;
            try {
                serverSocket.close();
            } finally {
                if (activeClient != null) {
                    // A hard close is intentional during application shutdown. On Windows,
                    // closing an SSLSocket concurrently with a blocked TLS read can otherwise
                    // leave the peer waiting until its read timeout even though serve() ended.
                    try {
                        activeClient.setSoLinger(true, 0);
                    } catch (SocketException ignored) {
                        // close() below remains the authoritative cleanup operation.
                    }
                    activeClient.close();
                }
            }
        }
    }

    private static final class InvalidFeedbackException extends Exception {
        private InvalidFeedbackException(String message) {
            super(message);
        }
    }

    /** Reads local configuration without putting credentials in source code or JVM arguments. */
    public static void main(String[] args) {
        String keyStorePath = System.getenv("CLASSPULSE_TLS_KEYSTORE");
        String passwordValue = System.getenv("CLASSPULSE_TLS_KEYSTORE_PASSWORD");
        if (keyStorePath == null || keyStorePath.isBlank() || passwordValue == null || passwordValue.isEmpty()) {
            System.err.println("Set CLASSPULSE_TLS_KEYSTORE and CLASSPULSE_TLS_KEYSTORE_PASSWORD before starting.");
            System.exit(1);
            return;
        }
        char[] password = passwordValue.toCharArray();
        try {
            SSLContext context;
            try {
                context = createSslContext(Path.of(keyStorePath), password);
            } finally {
                Arrays.fill(password, '\0');
            }
            try (SecureFeedbackServer server = new SecureFeedbackServer(context, DEFAULT_PORT)) {
                Thread shutdownHook = new Thread(() -> {
                    try {
                        server.close();
                    } catch (IOException exception) {
                        System.err.println("Unable to close the feedback server cleanly.");
                    }
                }, "feedback-shutdown");
                Runtime.getRuntime().addShutdownHook(shutdownHook);
                try {
                    server.serve();
                } finally {
                    try {
                        Runtime.getRuntime().removeShutdownHook(shutdownHook);
                    } catch (IllegalStateException exception) {
                        // JVM shutdown is already running the hook.
                    }
                }
            }
        } catch (IOException | GeneralSecurityException | IllegalArgumentException exception) {
            System.err.println("Unable to start/run the secure feedback server ("
                    + exception.getClass().getSimpleName() + "). Check the PKCS12 path, password,"
                    + " private key/certificate, and availability of port " + DEFAULT_PORT + ".");
            System.exit(1);
        }
    }
}
