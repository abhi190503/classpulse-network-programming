package com.classpulse.feedback;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.KeyStore;
import java.security.cert.Certificate;
import java.security.cert.X509Certificate;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Creates real CA-to-server certificate chains for JSSE integration tests. */
final class TlsTestMaterial {

    private static final String PASSWORD_ENV = "CLASSPULSE_TLS_TEST_PASSWORD";

    private TlsTestMaterial() {
    }

    static Path generateServerKeyStore(Path directory, char[] password, String serverAlias,
                                       boolean expired, boolean includeIpSan) throws Exception {
        Path keyStore = directory.resolve(serverAlias + ".p12");
        String caAlias = serverAlias + "-ca";
        runKeytool(directory.resolve(serverAlias + "-ca-keytool.log"), password, List.of(
                "-genkeypair", "-alias", caAlias, "-keyalg", "RSA", "-keysize", "2048",
                "-validity", "3650", "-dname", "CN=ClassPulse Test CA " + serverAlias,
                "-ext", "BC=ca:true,pathlen:0", "-ext", "KU=keyCertSign,cRLSign",
                "-storetype", "PKCS12", "-keystore", keyStore.toString(),
                "-storepass:env", PASSWORD_ENV, "-keypass:env", PASSWORD_ENV, "-noprompt"));

        List<String> serverCommand = new ArrayList<>(List.of(
                "-genkeypair", "-alias", serverAlias, "-keyalg", "RSA", "-keysize", "2048",
                "-validity", expired ? "1" : "30", "-dname", "CN=localhost",
                "-signer", caAlias, "-signerkeypass:env", PASSWORD_ENV,
                "-ext", "BC=ca:false", "-ext", "KU=digitalSignature,keyEncipherment",
                "-ext", includeIpSan ? "SAN=dns:localhost,ip:127.0.0.1" : "SAN=dns:localhost",
                "-ext", "EKU=serverAuth", "-storetype", "PKCS12", "-keystore", keyStore.toString(),
                "-storepass:env", PASSWORD_ENV, "-keypass:env", PASSWORD_ENV, "-noprompt"));
        if (expired) {
            serverCommand.addAll(List.of("-startdate", "2020/01/01 00:00:00"));
        }
        runKeytool(directory.resolve(serverAlias + "-server-keytool.log"), password, serverCommand);

        KeyStore identity = KeyStore.getInstance("PKCS12");
        try (InputStream input = Files.newInputStream(keyStore)) {
            identity.load(input, password);
        }
        identity.deleteEntry(caAlias);
        try (OutputStream output = Files.newOutputStream(keyStore)) {
            identity.store(output, password);
        }
        return keyStore;
    }

    static Path exportCaTrustStore(Path directory, Path identityPath, String serverAlias,
                                   char[] password) throws Exception {
        KeyStore identity = KeyStore.getInstance("PKCS12");
        try (InputStream input = Files.newInputStream(identityPath)) {
            identity.load(input, password);
        }
        Certificate[] chain = identity.getCertificateChain(serverAlias);
        if (chain == null || chain.length < 2 || !(chain[chain.length - 1] instanceof X509Certificate ca)
                || ca.getBasicConstraints() < 0) {
            throw new IllegalStateException("Test server identity must contain a CA-signed certificate chain.");
        }
        KeyStore trust = KeyStore.getInstance("PKCS12");
        trust.load(null, null);
        trust.setCertificateEntry(serverAlias + "-ca", ca);
        Path destination = directory.resolve(serverAlias + "-truststore.p12");
        try (OutputStream output = Files.newOutputStream(destination)) {
            trust.store(output, password);
        }
        return destination;
    }

    private static void runKeytool(Path log, char[] password, List<String> arguments) throws Exception {
        String executable = System.getProperty("os.name").startsWith("Windows") ? "keytool.exe" : "keytool";
        List<String> command = new ArrayList<>();
        command.add(Path.of(System.getProperty("java.home"), "bin", executable).toString());
        command.addAll(arguments);
        ProcessBuilder builder = new ProcessBuilder(command).redirectErrorStream(true).redirectOutput(log.toFile());
        builder.environment().put(PASSWORD_ENV, new String(password));
        Process process = builder.start();
        if (!process.waitFor(30, TimeUnit.SECONDS)) {
            process.destroyForcibly();
            assertTrue(process.waitFor(5, TimeUnit.SECONDS), "Timed-out keytool process must terminate");
            throw new IOException("keytool timed out while creating test certificate material");
        }
        assertEquals(0, process.exitValue(), () -> "keytool failed; see temporary log " + log);
    }
}
