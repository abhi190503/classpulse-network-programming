package com.classpulse.feedback;

import javax.net.ssl.SSLContext;
import javax.net.ssl.SSLHandshakeException;
import javax.net.ssl.SSLParameters;
import javax.net.ssl.SSLPeerUnverifiedException;
import javax.net.ssl.SSLSocket;
import javax.net.ssl.TrustManagerFactory;
import java.io.BufferedInputStream;
import java.io.ByteArrayOutputStream;
import java.io.EOFException;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.io.Reader;
import java.net.ConnectException;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.net.SocketTimeoutException;
import java.nio.ByteBuffer;
import java.nio.CharBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.GeneralSecurityException;
import java.security.KeyStore;
import java.security.KeyStoreException;
import java.security.cert.CertificateException;
import java.security.cert.X509Certificate;
import java.util.Arrays;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.TimeUnit;

/**
 * Reusable JSSE client and standalone console entry point. Each submission uses
 * a new, certificate-validated TLS connection and receives one server response.
 */
public final class SecureFeedbackClient {

    public static final String DEFAULT_HOST = "localhost";
    public static final int DEFAULT_PORT = SecureFeedbackServer.DEFAULT_PORT;
    public static final int DEFAULT_TIMEOUT_MILLIS = 10_000;
    public static final int MAX_RESPONSE_BYTES = 256;

    private static final String OK = "OK: Feedback received securely.";
    private static final Set<String> EXPECTED_RESPONSES = Set.of(
            OK,
            "ERROR: Feedback cannot be empty.",
            "ERROR: Feedback must be a valid UTF-8 line.",
            "ERROR: Feedback exceeds 4096 UTF-8 bytes."
    );

    private final SSLContext context;
    private final String host;
    private final int port;
    private final int timeoutMillis;

    public SecureFeedbackClient(SSLContext context, String host, int port) {
        this(context, host, port, DEFAULT_TIMEOUT_MILLIS);
    }

    SecureFeedbackClient(SSLContext context, String host, int port, int timeoutMillis) {
        this.context = Objects.requireNonNull(context, "TLS context is required.");
        if (host == null || host.isBlank()
                || host.codePoints().anyMatch(value -> Character.isWhitespace(value) || Character.isISOControl(value))) {
            throw new IllegalArgumentException("A server hostname or IP address without whitespace is required.");
        }
        if (port < 1 || port > 65535 || timeoutMillis <= 0) {
            throw new IllegalArgumentException("Use port 1-65535 and a positive socket timeout.");
        }
        this.host = host;
        this.port = port;
        this.timeoutMillis = timeoutMillis;
    }

    /** Loads a dedicated certificate-only PKCS12 truststore; no client private key is needed. */
    public static SSLContext createSslContext(Path trustStorePath, char[] password)
            throws IOException, GeneralSecurityException {
        Objects.requireNonNull(trustStorePath, "Truststore path is required.");
        Objects.requireNonNull(password, "Truststore password is required.");
        KeyStore trustStore = KeyStore.getInstance("PKCS12");
        try (InputStream input = Files.newInputStream(trustStorePath)) {
            trustStore.load(input, password);
        }
        boolean hasCertificate = false;
        var aliases = trustStore.aliases();
        while (aliases.hasMoreElements()) {
            String alias = aliases.nextElement();
            if (trustStore.isKeyEntry(alias)) {
                throw new KeyStoreException("Use a client truststore containing public certificates, without private or secret keys.");
            }
            hasCertificate |= trustStore.isCertificateEntry(alias);
        }
        if (!hasCertificate) {
            throw new KeyStoreException("The client truststore must contain at least one trusted certificate.");
        }
        TrustManagerFactory trustManagers = TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm());
        trustManagers.init(trustStore);
        SSLContext context = SSLContext.getInstance("TLS");
        context.init(null, trustManagers.getTrustManagers(), null);
        return context;
    }

    /** Creates a client using the same truststore environment as the console entry point. */
    public static SecureFeedbackClient fromEnvironment(String host, int port)
            throws IOException, GeneralSecurityException {
        return new SecureFeedbackClient(contextFromEnvironment(), host, port);
    }

    /** Allows an interface to validate a message before starting background network work. */
    public static void validateFeedback(String feedback) {
        encodeFeedback(feedback);
    }

    /**
     * Sends exactly one validated feedback line. I/O failure can leave delivery
     * uncertain, so this method deliberately does not retry a submission.
     */
    public FeedbackResult sendFeedback(String feedback) throws IOException {
        byte[] encoded = encodeFeedback(feedback);
        // TCP is only the transport. Application bytes are written exclusively to the SSLSocket.
        try (Socket transport = new Socket()) {
            transport.connect(new InetSocketAddress(host, port), timeoutMillis);
            // The explicit host preserves the intended identity for certificate/hostname checks.
            try (SSLSocket socket = (SSLSocket) context.getSocketFactory().createSocket(transport, host, port, true)) {
                socket.setSoTimeout(timeoutMillis);
                SSLParameters parameters = socket.getSSLParameters();
                parameters.setProtocols(new String[]{"TLSv1.3", "TLSv1.2"});
                parameters.setEndpointIdentificationAlgorithm("HTTPS");
                socket.setSSLParameters(parameters);
                socket.startHandshake();
                checkPeerValidity(socket);

                try (OutputStream output = socket.getOutputStream();
                     InputStream input = new BufferedInputStream(socket.getInputStream())) {
                    output.write(encoded);
                    output.write('\n');
                    output.flush();
                    String response = readResponse(socket, input);
                    return new FeedbackResult(response, socket.getSession().getProtocol(),
                            socket.getSession().getCipherSuite());
                }
            }
        }
    }

    private static void checkPeerValidity(SSLSocket socket) throws SSLHandshakeException {
        try {
            var certificates = socket.getSession().getPeerCertificates();
            if (certificates.length == 0 || !(certificates[0] instanceof X509Certificate certificate)) {
                throw new SSLHandshakeException("Server did not present an X.509 identity.");
            }
            // A directly trusted self-signed leaf is a trust anchor; check its dates explicitly.
            certificate.checkValidity();
        } catch (CertificateException | SSLPeerUnverifiedException exception) {
            SSLHandshakeException failure = new SSLHandshakeException("Server certificate is unverified or outside its validity period.");
            failure.initCause(exception);
            throw failure;
        }
    }

    private static byte[] encodeFeedback(String feedback) {
        if (feedback == null || feedback.isBlank()) {
            throw new IllegalArgumentException("Feedback cannot be empty.");
        }
        // A valid UTF-8 encoding cannot be shorter than its UTF-16 code-unit count.
        if (feedback.length() > SecureFeedbackServer.MAX_FEEDBACK_BYTES) {
            throw new IllegalArgumentException("Feedback exceeds 4096 UTF-8 bytes.");
        }
        if (feedback.codePoints().anyMatch(value -> (Character.isISOControl(value) && value != '\t')
                || value == 0x2028 || value == 0x2029)) {
            throw new IllegalArgumentException("Feedback must be one line without control characters.");
        }
        ByteBuffer encoded;
        try {
            encoded = StandardCharsets.UTF_8.newEncoder().encode(CharBuffer.wrap(feedback));
        } catch (CharacterCodingException exception) {
            throw new IllegalArgumentException("Feedback must contain valid Unicode text.");
        }
        if (encoded.remaining() > SecureFeedbackServer.MAX_FEEDBACK_BYTES) {
            throw new IllegalArgumentException("Feedback exceeds 4096 UTF-8 bytes.");
        }
        byte[] bytes = new byte[encoded.remaining()];
        encoded.get(bytes);
        return bytes;
    }

    private String readResponse(SSLSocket socket, InputStream input) throws IOException {
        long deadline = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(timeoutMillis);
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        while (true) {
            long remaining = deadline - System.nanoTime();
            if (remaining <= 0) {
                throw new SocketTimeoutException("Server response deadline exceeded.");
            }
            socket.setSoTimeout((int) Math.max(1, TimeUnit.NANOSECONDS.toMillis(remaining)));
            int next = input.read();
            if (next == -1) {
                throw new EOFException("Server closed before a complete confirmation; delivery may be unknown.");
            }
            if (next == '\n') {
                break;
            }
            if (bytes.size() == MAX_RESPONSE_BYTES + 1) {
                throw new IOException("Server response exceeds the protocol size limit.");
            }
            bytes.write(next);
        }
        byte[] encoded = bytes.toByteArray();
        int length = encoded.length;
        if (length > 0 && encoded[length - 1] == '\r') {
            length--;
        }
        if (length > MAX_RESPONSE_BYTES) {
            throw new IOException("Server response exceeds the protocol size limit.");
        }
        String response;
        try {
            response = StandardCharsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(encoded, 0, length)).toString();
        } catch (CharacterCodingException exception) {
            throw new IOException("Server response is not valid UTF-8.", exception);
        }
        if (!EXPECTED_RESPONSES.contains(response)) {
            throw new IOException("Unexpected server response; feedback was not confirmed.");
        }
        return response;
    }

    /** A validated protocol response plus the negotiated TLS session details. */
    public record FeedbackResult(String response, String protocol, String cipherSuite) {
    }

    private static SSLContext contextFromEnvironment() throws IOException, GeneralSecurityException {
        String path = System.getenv("CLASSPULSE_TLS_TRUSTSTORE");
        String passwordValue = System.getenv("CLASSPULSE_TLS_TRUSTSTORE_PASSWORD");
        if (path == null || path.isBlank() || passwordValue == null || passwordValue.isEmpty()) {
            throw new IllegalArgumentException("Load CLASSPULSE_TLS_TRUSTSTORE and CLASSPULSE_TLS_TRUSTSTORE_PASSWORD first.");
        }
        char[] password = passwordValue.toCharArray();
        try {
            return createSslContext(Path.of(path), password);
        } finally {
            Arrays.fill(password, '\0');
        }
    }

    private static int parsePort(String value) {
        try {
            return Integer.parseInt(value);
        } catch (NumberFormatException exception) {
            throw new IllegalArgumentException("Port must be a number from 1 to 65535.");
        }
    }

    private static String readConsoleLine(Reader input) throws IOException {
        StringBuilder line = new StringBuilder();
        int next;
        while ((next = input.read()) != -1 && next != '\n' && next != '\r') {
            if (line.length() == SecureFeedbackServer.MAX_FEEDBACK_BYTES + 1) {
                throw new IllegalArgumentException("Feedback exceeds 4096 UTF-8 bytes.");
            }
            line.append((char) next);
        }
        if (next == -1 && line.isEmpty()) {
            throw new IllegalArgumentException("No feedback line was provided.");
        }
        return line.toString();
    }

    /** Reads one feedback line from stdin; optional arguments select host and port. */
    public static void main(String[] args) {
        int exitCode = 1;
        try {
            if (args.length > 2) {
                throw new IllegalArgumentException("Usage: SecureFeedbackClient [host [port]]. Enter feedback at the prompt.");
            }
            String host = args.length >= 1 ? args[0] : DEFAULT_HOST;
            int port = args.length == 2 ? parsePort(args[1]) : DEFAULT_PORT;
            SecureFeedbackClient client = fromEnvironment(host, port);
            System.out.println("ClassPulse secure feedback client -> " + host + ":" + port);
            System.out.print("Enter private feedback (one line, max 4096 UTF-8 bytes): ");
            System.out.flush();
            // Read the supplied stdin stream, including redirected input; do not open a separate console.
            // JVM-owned stdin stays open; the client closes every network resource it owns.
            Reader input = new InputStreamReader(System.in, StandardCharsets.UTF_8.newDecoder());
            FeedbackResult result = client.sendFeedback(readConsoleLine(input));
            System.out.println("Verified " + result.protocol() + " / " + result.cipherSuite());
            if (OK.equals(result.response())) {
                System.out.println(result.response());
                exitCode = 0;
            } else {
                System.err.println(result.response());
            }
        } catch (SSLHandshakeException exception) {
            System.err.println("ERROR: TLS verification/handshake failed. Check the trusted certificate, its validity dates, and server hostname.");
        } catch (SocketTimeoutException exception) {
            System.err.println("ERROR: Connection, TLS handshake, or response timed out. Check the server before retrying; delivery may be unknown.");
        } catch (ConnectException exception) {
            System.err.println("ERROR: Cannot connect. Start the feedback server and check its hostname and port.");
        } catch (IllegalArgumentException exception) {
            System.err.println("ERROR: " + exception.getMessage());
        } catch (IOException | GeneralSecurityException exception) {
            System.err.println("ERROR: Feedback was not confirmed (" + exception.getClass().getSimpleName()
                    + "). Check the client truststore and network connection; check the server before retrying.");
        }
        if (exitCode != 0) {
            System.exit(exitCode);
        }
    }
}
