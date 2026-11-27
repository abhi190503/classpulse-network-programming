package com.classpulse.feedback;

import javax.net.ssl.SSLContext;
import javax.net.ssl.SSLHandshakeException;
import javax.net.ssl.SSLParameters;
import javax.net.ssl.SSLSocket;
import javax.net.ssl.TrustManagerFactory;
import java.io.BufferedReader;
import java.io.BufferedWriter;
import java.io.InputStreamReader;
import java.io.OutputStreamWriter;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.KeyStore;
import java.security.MessageDigest;
import java.security.cert.CertificateFactory;
import java.security.cert.X509Certificate;
import java.security.interfaces.RSAPublicKey;
import java.util.Arrays;
import java.util.HexFormat;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

/**
 * Manual Step 3 check of the real development stores, without a production client.
 * Run after loading the TLS environment and compiling the server:
 * java -cp target/classes src/test/java/com/classpulse/feedback/VerifyDevelopmentTls.java
 */
public final class VerifyDevelopmentTls {

    private static final String ALIAS = "feedback-server";
    private static final String CA_ALIAS = "classpulse-development-ca";
    private static final String OK = "OK: Feedback received securely.";

    private VerifyDevelopmentTls() {
    }

    public static void main(String[] args) throws Exception {
        Path identityPath = Path.of(requiredEnvironment("CLASSPULSE_TLS_KEYSTORE"));
        Path trustPath = Path.of(requiredEnvironment("CLASSPULSE_TLS_TRUSTSTORE"));
        char[] identityPassword = null;
        char[] trustPassword = null;
        SSLContext serverContext;
        SSLContext trustedClient;
        X509Certificate certificate;
        X509Certificate caCertificate;
        try {
            identityPassword = requiredEnvironment("CLASSPULSE_TLS_KEYSTORE_PASSWORD").toCharArray();
            trustPassword = requiredEnvironment("CLASSPULSE_TLS_TRUSTSTORE_PASSWORD").toCharArray();
            KeyStore identity = readStore(identityPath, identityPassword);
            KeyStore trust = readStore(trustPath, trustPassword);
            if (!identity.entryInstanceOf(ALIAS, KeyStore.PrivateKeyEntry.class)) {
                throw new IllegalStateException("The server store must contain the feedback-server private key.");
            }
            var aliases = trust.aliases();
            while (aliases.hasMoreElements()) {
                if (trust.isKeyEntry(aliases.nextElement())) {
                    throw new IllegalStateException("The client truststore must not contain private or secret keys.");
                }
            }
            certificate = (X509Certificate) identity.getCertificate(ALIAS);
            var identityChain = identity.getCertificateChain(ALIAS);
            if (identityChain == null || identityChain.length != 2
                    || !(identityChain[1] instanceof X509Certificate chainCa)) {
                throw new IllegalStateException("The server identity must contain its leaf and development CA chain.");
            }
            caCertificate = chainCa;
            certificate.checkValidity();
            caCertificate.checkValidity();
            certificate.verify(caCertificate.getPublicKey());
            caCertificate.verify(caCertificate.getPublicKey());
            if (!(certificate.getPublicKey() instanceof RSAPublicKey rsa) || rsa.getModulus().bitLength() != 3072
                    || !"SHA256withRSA".equalsIgnoreCase(certificate.getSigAlgName())
                    || certificate.getBasicConstraints() != -1
                    || certificate.getExtendedKeyUsage() == null
                    || !certificate.getExtendedKeyUsage().contains("1.3.6.1.5.5.7.3.1")) {
                throw new IllegalStateException("Expected an RSA 3072 SHA256withRSA server-authentication leaf certificate.");
            }
            boolean[] caUsage = caCertificate.getKeyUsage();
            if (!(caCertificate.getPublicKey() instanceof RSAPublicKey caRsa)
                    || caRsa.getModulus().bitLength() != 3072
                    || caCertificate.getBasicConstraints() != 0
                    || caUsage == null || caUsage.length <= 5 || !caUsage[5]) {
                throw new IllegalStateException("Expected an RSA 3072 path-length-zero certificate authority.");
            }
            try (var input = Files.newInputStream(identityPath.resolveSibling("feedback-server.crt"))) {
                if (!certificate.equals(CertificateFactory.getInstance("X.509").generateCertificate(input))) {
                    throw new IllegalStateException("The exported public certificate must match the server identity.");
                }
            }
            var names = certificate.getSubjectAlternativeNames();
            if (names == null
                    || names.stream().noneMatch(name -> Integer.valueOf(2).equals(name.get(0))
                            && "localhost".equals(name.get(1)))
                    || names.stream().noneMatch(name -> Integer.valueOf(7).equals(name.get(0))
                            && "127.0.0.1".equals(name.get(1)))) {
                throw new IllegalStateException("Certificate SAN must include DNS localhost and IP 127.0.0.1.");
            }
            try (var input = Files.newInputStream(identityPath.resolveSibling("feedback-ca.crt"))) {
                if (!caCertificate.equals(CertificateFactory.getInstance("X.509").generateCertificate(input))) {
                    throw new IllegalStateException("The exported CA certificate must match the server chain.");
                }
            }
            if (!trust.isCertificateEntry(CA_ALIAS) || !caCertificate.equals(trust.getCertificate(CA_ALIAS))) {
                throw new IllegalStateException("The client truststore must contain the server chain's public CA certificate.");
            }
            serverContext = SecureFeedbackServer.createSslContext(identityPath, identityPassword);
            trustedClient = clientContext(trust);
        } finally {
            if (identityPassword != null) {
                Arrays.fill(identityPassword, '\0');
            }
            if (trustPassword != null) {
                Arrays.fill(trustPassword, '\0');
            }
        }
        String fingerprint = HexFormat.ofDelimiter(":").withUpperCase()
                .formatHex(MessageDigest.getInstance("SHA-256").digest(certificate.getEncoded()));
        System.out.println("Server store: private key and CA-signed certificate chain verified.");
        System.out.println("Client truststore: matching public CA certificate; no private keys.");
        System.out.println("Certificate SHA-256: " + fingerprint);
        System.out.println("Certificate valid until: " + certificate.getNotAfter().toInstant());

        var executor = Executors.newSingleThreadExecutor();
        try (SecureFeedbackServer server = new SecureFeedbackServer(serverContext, 0)) {
            var serving = executor.submit(() -> {
                server.serve();
                return null;
            });
            try {
                for (String protocol : new String[]{"TLSv1.2", "TLSv1.3"}) {
                    for (String host : new String[]{"localhost", "127.0.0.1"}) {
                        try (SSLSocket client = connect(trustedClient, server.getPort(), host, protocol)) {
                            if (!protocol.equals(client.getSession().getProtocol())) {
                                throw new IllegalStateException("Unexpected negotiated TLS version.");
                            }
                            exchangeFeedback(client);
                            System.out.println("PASS: verified " + protocol + " feedback using " + host);
                        }
                    }
                }
                expectHandshakeRejection(trustedClient, server.getPort(), "wrong.classpulse.invalid");
                System.out.println("PASS: wrong hostname rejected.");
                expectHandshakeRejection(clientContext(null), server.getPort(), "localhost");
                System.out.println("PASS: client without development certificate trust rejected the server.");
            } finally {
                server.close();
                serving.get(5, TimeUnit.SECONDS);
            }
        } finally {
            executor.shutdownNow();
            if (!executor.awaitTermination(5, TimeUnit.SECONDS)) {
                throw new IllegalStateException("Verification server did not terminate.");
            }
        }
        System.out.println("Development certificate and truststore verification completed successfully.");
    }

    private static KeyStore readStore(Path path, char[] password) throws Exception {
        KeyStore store = KeyStore.getInstance("PKCS12");
        try (var input = Files.newInputStream(path)) {
            store.load(input, password);
        }
        return store;
    }

    private static SSLContext clientContext(KeyStore trust) throws Exception {
        TrustManagerFactory managers = TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm());
        managers.init(trust);
        SSLContext context = SSLContext.getInstance("TLS");
        context.init(null, managers.getTrustManagers(), null);
        return context;
    }

    private static SSLSocket connect(SSLContext context, int port, String host, String protocol) throws Exception {
        Socket transport = new Socket();
        SSLSocket client = null;
        try {
            // Layering tests a chosen certificate hostname while always connecting locally.
            transport.connect(new InetSocketAddress("127.0.0.1", port), 5_000);
            client = (SSLSocket) context.getSocketFactory().createSocket(transport, host, port, true);
            client.setSoTimeout(5_000);
            SSLParameters parameters = client.getSSLParameters();
            parameters.setProtocols(new String[]{protocol});
            parameters.setEndpointIdentificationAlgorithm("HTTPS");
            client.setSSLParameters(parameters);
            client.startHandshake();
            return client;
        } catch (Exception exception) {
            if (client != null) {
                client.close();
            } else {
                transport.close();
            }
            throw exception;
        }
    }

    private static void exchangeFeedback(SSLSocket client) throws Exception {
        try (var writer = new BufferedWriter(new OutputStreamWriter(client.getOutputStream(), StandardCharsets.UTF_8));
             var reader = new BufferedReader(new InputStreamReader(client.getInputStream(), StandardCharsets.UTF_8))) {
            writer.write("Step 3 development certificate verification.\n");
            writer.flush();
            if (!OK.equals(reader.readLine())) {
                throw new IllegalStateException("The TLS server did not confirm feedback receipt.");
            }
        }
    }

    private static void expectHandshakeRejection(SSLContext context, int port, String host) throws Exception {
        try (SSLSocket ignored = connect(context, port, host, "TLSv1.2")) {
            throw new IllegalStateException("An invalid certificate identity was unexpectedly accepted.");
        } catch (SSLHandshakeException expected) {
            // JSSE's normal certificate and hostname checks must reject the connection.
        }
    }

    private static String requiredEnvironment(String name) {
        String value = System.getenv(name);
        if (value == null || value.isEmpty()) {
            throw new IllegalStateException("Load the local TLS environment first; missing " + name);
        }
        return value;
    }
}
