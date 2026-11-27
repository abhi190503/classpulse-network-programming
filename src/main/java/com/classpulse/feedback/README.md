# CP-05 Steps 2-5: TLS server, certificate setup, client, and Swing UI

These steps implement a standalone server, console client, and student Swing UI in
`com.classpulse.feedback`. They do not require the launcher, another module,
a database, or an external framework. The shared
Maven configuration already provides Java 21 and JUnit 5, so it is unchanged.
Step 3 adds reproducible Windows development certificate/truststore setup and
verification of the actual generated files. Step 4 adds the independently
runnable `SecureFeedbackClient` for sending feedback through a verified TLS connection.
Step 5 adds `SecureFeedbackUI`, which uses that same client from a Swing window.

## 1. How the server works

1. `main()` reads `CLASSPULSE_TLS_KEYSTORE` and
   `CLASSPULSE_TLS_KEYSTORE_PASSWORD`. Missing configuration produces a clear
   startup error and exit status 1. Passwords are never printed.
2. `createSslContext()` loads a PKCS12 `KeyStore` containing a private key and its
   certificate chain. A `KeyManagerFactory` makes that identity available to
   JSSE. `SSLContext` supplies the TLS socket factory. The mutable password copy
   is cleared immediately after loading; environment strings cannot be erased
   from Java memory in the same way.
3. The constructor binds an `SSLServerSocket` to port **5005**, allowing only
   **TLS 1.2 and TLS 1.3**. Tests pass port `0` and use `getPort()` to discover the
   operating system's allocated port.
4. `serve()` accepts `SSLSocket` connections in a loop. `handleClient()` explicitly
   calls `startHandshake()` before reading application data. The certificate and
   TLS algorithms participate in a real JSSE handshake; the console reports the
   negotiated protocol and cipher suite.
5. `readFeedback()` reads a bounded UTF-8 line, validates it, and returns the
   feedback. `handleClient()` displays valid feedback locally and sends a reply
   through the same encrypted socket. Try-with-resources closes the connection.
6. Client TLS, timeout, and I/O failures are reported without ending the accept
   loop. `close()` closes both the listener and any active client, so shutdown
   also interrupts blocked network reads. `main()` registers this cleanup as a
   JVM shutdown hook for Ctrl+C.

The server handles one client at a time for this standalone demonstration.
Handshake reads have a 10-second socket timeout. After the handshake, the whole
feedback line must arrive within 10 seconds, including clients that trickle in
bytes. This is a small classroom demonstration, not a high-concurrency service.
Feedback is intentionally displayed in the server console; use example messages
when recording or sharing demonstrations.

## 2. Wire protocol

Use **one line per TLS connection**, encoded as UTF-8, terminated by LF (`\n`)
or CRLF (`\r\n`). The server sends one UTF-8 line and closes the connection.

| Input | Reply |
|---|---|
| Nonblank valid feedback | `OK: Feedback received securely.` |
| Empty or whitespace-only feedback | `ERROR: Feedback cannot be empty.` |
| Malformed UTF-8, embedded control characters, or EOF before a line terminator | `ERROR: Feedback must be a valid UTF-8 line.` |
| More than 4096 UTF-8 payload bytes | `ERROR: Feedback exceeds 4096 UTF-8 bytes.` |

The size limit excludes the LF/CRLF terminator and measures **bytes**, so some
Unicode characters occupy more than one byte. Tabs are allowed; embedded CR,
terminal escape characters, and Unicode line/paragraph separators are rejected.
Only the first line is processed. If the TLS handshake fails, no application
reply is sent. A timed-out or disconnected client is closed; a reply cannot be
guaranteed after the client has disconnected.

## 3. Select Java 21

Run these commands from the repository root in **PowerShell**. JDK 21 must be
installed. Read its registered Windows location, then update this terminal:

```powershell
$env:JAVA_HOME = [Environment]::GetEnvironmentVariable('JAVA_HOME', 'Machine')
$env:Path = "$env:JAVA_HOME\bin;$env:Path"
java -version
mvn -version
```

Both commands should report Java 21. Maven 3.9+ is required by the project.
If Windows `JAVA_HOME` points elsewhere, set it in this terminal to your actual
JDK 21 installation directory instead. These commands change only this terminal.

## 4. Step 3: generate and load the development certificate and truststore

Keep all generated TLS files **outside the repository**. The existing root
`.gitignore` does not exclude PKCS12 files, so do not copy them into the project.
The helpers use Java 21's `keytool` and Windows PowerShell 5.1 or PowerShell 7
on Windows; no OpenSSL installation is required. After selecting Java 21 above,
run generation **once**:

```powershell
.\src\main\java\com\classpulse\feedback\Setup-DevelopmentTls.ps1
```

The script creates `%USERPROFILE%\.classpulse-tls\` and restricts access to
your Windows account and SYSTEM. It refuses destinations inside this repository.
It creates these files:

| File | Purpose |
|---|---|
| `feedback-server.p12` | Server PKCS12 keystore: private key and CA-signed certificate chain, alias `feedback-server` (`PrivateKeyEntry`). Keep on the server. |
| `feedback-server.crt` | PEM public server certificate for inspection. |
| `feedback-ca.crt` | PEM public development CA certificate. It contains no private key. |
| `feedback-client-truststore.p12` | Client PKCS12 truststore containing only the public development CA certificate (`trustedCertEntry`). |
| `server-password.dpapi` | Windows-encrypted random server keystore password. |
| `client-password.dpapi` | Windows-encrypted independent random client truststore password. |

The script creates an RSA 3072, SHA256withRSA development CA with a path length
of zero, then uses it to sign a separate server certificate valid for 365 days.
The leaf has server-authentication usage and SANs `DNS:localhost` and
`IP:127.0.0.1`; the CA has only certificate-signing and CRL-signing usage.
The server's private-key password equals its keystore password, as required by
the Java loader. The client truststore has a different password.

The setup helper generates the CA and signed server identity, exports both public
certificates, imports only the CA into the dedicated client truststore, and then
removes the CA private key from the server store while retaining the certificate
chain. All keytool passwords
use `-storepass:env`/`-keypass:env` and temporary process environment variables,
which the helper restores afterward. No passwords are embedded in the scripts
or printed. It does not alter Java's shared `cacerts` truststore.

Some antivirus products intercept TLS, including loopback connections, and replace
the server certificate. ClassPulse deliberately rejects a substituted certificate.
If Avast Web Guard intercepts the local connection, add `127.0.0.1` (without a
scheme, port, or path) as a Website/Domain exception before running the TLS tests
or demonstration. Avast displays the resulting HTTP and HTTPS loopback patterns.
Do not import the Avast interception root into the ClassPulse truststore and do not
disable certificate or hostname validation.

Windows DPAPI encrypts the saved passwords for **the same Windows user on the
same computer**. These files are not portable password backups. PowerShell
decrypts them when loading the environment; passwords then exist in process
memory/environment because the Java server requires that interface. They are
not saved in user or machine environment settings. See
[Microsoft's SecureString documentation](https://learn.microsoft.com/en-us/powershell/module/microsoft.powershell.security/convertfrom-securestring?view=powershell-5.1).

An existing complete setup is left unchanged. A partial setup causes an error;
the helper does not delete or replace keys. To intentionally create a separate
identity, pass a new, empty directory outside Git with `-TlsDirectory` and use
that same argument with the environment loader. Only import public certificates
whose identity you have verified; do not share the server keystore or its password.

In **each new terminal** used for the server or verification, load the settings:

```powershell
. .\src\main\java\com\classpulse\feedback\Use-DevelopmentTls.ps1
```

This sets `CLASSPULSE_TLS_KEYSTORE`, `CLASSPULSE_TLS_KEYSTORE_PASSWORD`,
`CLASSPULSE_TLS_TRUSTSTORE`, and `CLASSPULSE_TLS_TRUSTSTORE_PASSWORD` for the
current process and programs started from it. It does not refresh `JAVA_HOME`;
select Java 21 first if your terminal still finds Java 23. It also cannot change
the environment of another terminal that is already running.

Verify the actual development files after compiling the server:

```powershell
mvn -B compile
java -cp target/classes src/test/java/com/classpulse/feedback/VerifyDevelopmentTls.java
```

The verification checks matching exported/stored certificates, entry types,
validity, RSA 3072/SHA256withRSA, server-authentication usage, and the SANs. It
prints the public SHA-256 fingerprint, negotiates both TLS 1.2 and 1.3 for
`localhost` and `127.0.0.1`, submits feedback, and checks hostname/untrusted
certificate rejection. It starts a temporary server on port `0` and closes it
when finished. This checks **your real files**; the JUnit suite separately
generates disposable test identities and does not depend on your local setup.

To inspect certificate metadata manually after loading the environment:

```powershell
& "$env:JAVA_HOME\bin\keytool.exe" -list -v -storetype PKCS12 `
  -keystore $env:CLASSPULSE_TLS_KEYSTORE `
  -storepass:env CLASSPULSE_TLS_KEYSTORE_PASSWORD

& "$env:JAVA_HOME\bin\keytool.exe" -list -v -storetype PKCS12 `
  -keystore $env:CLASSPULSE_TLS_TRUSTSTORE `
  -storepass:env CLASSPULSE_TLS_TRUSTSTORE_PASSWORD
```

The server entry should be `PrivateKeyEntry`; the client entry should be
`trustedCertEntry`. The public certificate fingerprints should match.

The Subject Alternative Name (SAN) covers `localhost` and `127.0.0.1`. A client
must connect using a name/IP covered by the certificate. For a classroom LAN,
generate a certificate with the actual server DNS name/IP in SAN and distribute
its public certificate securely; this localhost certificate will not match an
arbitrary LAN address. This is server-authenticated TLS, without student client
certificates or an authentication system.

See the [Java 21 keytool documentation](https://docs.oracle.com/en/java/javase/21/docs/specs/man/keytool.html)
for SAN extensions and password environment options.

## 5. Build, test, and run

In the terminal where the two server environment variables were set:

```powershell
mvn -B clean test
java -cp target/classes com.classpulse.feedback.SecureFeedbackServer
```

Alternatively, after `mvn -B package`, run the server class from the JAR:

```powershell
java -cp target/classpulse-network-programming-1.0.0-SNAPSHOT.jar com.classpulse.feedback.SecureFeedbackServer
```

The JAR's existing `java -jar` entry point remains the shared launcher. Using
`-cp` selects the independent feedback server without changing that launcher.

Example output (the cipher depends on negotiation):

```text
ClassPulse secure feedback server listening on TLS/TCP port 5005
Enabled protocols: TLSv1.3, TLSv1.2
TLS connection established: TLSv1.3 / TLS_AES_256_GCM_SHA384
Private feedback: Please explain the TLS handshake again.
```

Press **Ctrl+C** to stop. Startup errors identify their exception type and ask
you to check the PKCS12 path, password, private key/certificate, and port. A
certificate-only truststore cannot serve as the server's private keystore.

## 6. Step 4: run the TLS feedback client

The client reads `CLASSPULSE_TLS_TRUSTSTORE` and
`CLASSPULSE_TLS_TRUSTSTORE_PASSWORD`, using the client truststore created in
Step 3. It does not need the server's private keystore or private key. The local
environment helper loads both server and client settings for convenience, but
the client reads only the two truststore variables.

First select Java 21 as shown in section 3 and build from the repository root:

```powershell
mvn -B clean test
```

Then use two PowerShell terminals. In **terminal A**, select Java 21, load the
TLS settings, and start the server. If a server is already listening on 5005,
keep that instance running instead of starting a second one:

```powershell
$env:JAVA_HOME = [Environment]::GetEnvironmentVariable('JAVA_HOME', 'Machine')
$env:Path = "$env:JAVA_HOME\bin;$env:Path"
. .\src\main\java\com\classpulse\feedback\Use-DevelopmentTls.ps1
java -cp target/classes com.classpulse.feedback.SecureFeedbackServer
```

In **terminal B**, select the same JDK and run the client:

```powershell
$env:JAVA_HOME = [Environment]::GetEnvironmentVariable('JAVA_HOME', 'Machine')
$env:Path = "$env:JAVA_HOME\bin;$env:Path"
. .\src\main\java\com\classpulse\feedback\Use-DevelopmentTls.ps1
java -cp target/classes com.classpulse.feedback.SecureFeedbackClient
```

When prompted, type one feedback line, such as
`Please explain the TLS handshake again.`, then press Enter. The client defaults
to `localhost:5005`. Its output after a successful exchange includes:

```text
Verified TLSv1.3 / TLS_AES_256_GCM_SHA384
OK: Feedback received securely.
```

The server displays the feedback. The negotiated TLS version/cipher may differ.
The client sends one message, reads one confirmation, closes its connection,
and exits. Run the client again for another message. Host and port can be given
as optional arguments; feedback is entered through standard input, so it is
not placed in command-line arguments or shell history:

```powershell
java -cp target/classes com.classpulse.feedback.SecureFeedbackClient localhost 5005
```

`createSslContext()` loads the PKCS12 truststore and initializes a normal
`TrustManagerFactory`. The constructor records the server endpoint.
`sendFeedback()` validates the text, connects, enables TLS 1.2/1.3 and HTTPS
endpoint identification, and explicitly completes `startHandshake()` before
writing any feedback. The presented certificate's validity dates are also
checked before sending, including the CA-signed development certificate.
The underlying TCP socket supplies a connection timeout and is wrapped in an
`SSLSocket` using the requested hostname; all feedback goes through that TLS socket.
Endpoint identification verifies the hostname; it does
not turn this protocol into HTTP. `FeedbackResult` returns the server response,
negotiated protocol, and cipher suite to a caller. `main()` provides the console
prompt and displays the result. Owned sockets and streams use try-with-resources.

Blank input, embedded line breaks/control characters, malformed Unicode, and
messages over 4096 UTF-8 bytes are rejected before connecting. Server replies
are bounded and strictly checked before display. A server rejection is reported
as an error rather than a successful receipt. Missing/invalid truststore settings,
untrusted certificates, hostname mismatches, unavailable servers, and socket
timeouts produce explanatory errors and a nonzero exit status. No certificate
checks are disabled, and no trust-all manager is used.

The default timeout is 10 seconds for TCP connection and socket reads; the whole
response line also has a deadline. This does not impose a deadline on DNS lookup
or every possible write. After a connection failure during submission, delivery
may be unknown: check the server before retrying. The client never retries
automatically, which avoids unintentionally submitting feedback twice.

`SecureFeedbackClientTest` uses real TLS sockets, temporary certificates, and
port `0`; it does not depend on your local development files. Run all tests with
`mvn -B clean test`, or only client tests with
`mvn -B -Dtest=SecureFeedbackClientTest test`.

## 7. Step 5: send feedback from the student Swing window

Build with Java 21 selected, using `mvn -B clean test`. In **terminal A**, keep
the server from section 6 running on port **5005**. In **terminal B**, select
Java 21, load the Step 3 settings, and launch the window:

```powershell
$env:JAVA_HOME = [Environment]::GetEnvironmentVariable('JAVA_HOME', 'Machine')
$env:Path = "$env:JAVA_HOME\bin;$env:Path"
. .\src\main\java\com\classpulse\feedback\Use-DevelopmentTls.ps1
java -cp target/classes com.classpulse.feedback.SecureFeedbackUI
```

Keep **Server** as `localhost` and **Port** as `5005` for the local demo. The
endpoint fields are editable; the certificate must cover whichever hostname or
IP you use. The Step 3 certificate also covers `127.0.0.1`.

1. Type a feedback message in **Your feedback**. The byte counter shows its
   UTF-8 size against the **4096-byte** limit.
2. Click **Send securely** or press **Enter** in the feedback box. Text wraps
   visually, but the protocol still accepts one line; actual pasted line breaks
   are rejected rather than silently removed.
3. While sending, the progress indicator runs and the message, endpoint fields,
   Send, and Clear controls are disabled to prevent duplicate or ambiguous edits.
4. After the server confirms receipt, the window shows
   `OK: Feedback received securely.` and the negotiated TLS protocol/cipher. It
   clears the sent message and enables the controls for another submission.
5. The server terminal displays `Private feedback: <your message>`.

The complete workflow is:

```text
Student Swing UI -> verified TLS client -> TLS server -> feedback received -> confirmation in Swing UI
```

The UI reports success only after the exact server confirmation. It does not
claim that a TLS connection is verified merely because the window has opened.
Blank, oversized, malformed, or multiline feedback is rejected before network
work. Certificate/hostname failures, connection errors, and timeouts show an
error in the window and retain the message. No automatic retry occurs. **Clear**
removes an unsent draft and resets the status. Closing the window during a
request does not guarantee that feedback was not delivered; check the server
before resubmitting if no confirmation was seen.

`SecureFeedbackUI` is a `JPanel` with a standalone `JFrame` entry point. Swing
controls are created and updated on the Event Dispatch Thread (EDT).
`SwingWorker.doInBackground()` loads the truststore and performs the TLS request
off the EDT, so networking and cryptographic initialization do not freeze the
window. `done()` displays the result and restores the controls on the EDT.
See the [Java 21 SwingWorker threading contract](https://docs.oracle.com/en/java/javase/21/docs/api/java.desktop/javax/swing/SwingWorker.html).

The panel reuses `SecureFeedbackClient.validateFeedback()` for the same message
rules as the console client, and `SecureFeedbackClient.fromEnvironment()` for
the same certificate-validated TLS configuration. There are no password fields
or embedded credentials. The shared launcher and Maven configuration do not
need changes; all Step 5 production and test code stays in the feedback package.

`SecureFeedbackUITest` exercises the actual panel without opening a desktop
window. Its workflow tests click the real Send button on the EDT, use the
production client and server on port `0`, check received UTF-8 feedback, and
check the confirmation displayed in the panel. Other cases cover validation,
UI responsiveness, duplicate prevention, certificate rejection, and error
retention. Run the complete suite normally, or explicitly use headless mode:

```powershell
mvn -B clean test
mvn -B '-Djava.awt.headless=true' -Dtest=SecureFeedbackUITest test
```

An optional desktop verification helper uses the actual Step 3 TLS files and
a temporary server on port `0`. It opens the real Swing window, clicks Send
with Java `Robot`, checks the server receipt and UI confirmation, renders only
the confirmed Swing panel into an image, and closes the temporary window/server. In an interactive Windows
desktop, after loading `Use-DevelopmentTls.ps1`, run:

```powershell
mvn -B test-compile
java -cp 'target/test-classes;target/classes' com.classpulse.feedback.VerifySwingWorkflow
```

The verified UI image is saved as `target/feedback-ui-workflow.png`. Desktop
overlays and other applications are excluded from this image. This manual
check is not part of CI and requires desktop access. A separate layout preview
can run without a desktop or TLS files:

```powershell
java '-Djava.awt.headless=true' -cp 'target/test-classes;target/classes' com.classpulse.feedback.VerifySwingWorkflow --render-only
```

That preview creates `target/feedback-ui-preview.png` without making a network
connection; it is a layout check and does not demonstrate TLS delivery.

## 8. Optional: verify with a certificate-validating JShell client

This is a demonstration snippet, not an additional production client module.
Open a **second PowerShell terminal**, select JDK 21 as above, then set the public
truststore and password environment with the loader:

```powershell
. .\src\main\java\com\classpulse\feedback\Use-DevelopmentTls.ps1
jshell
```

Paste into JShell. Keep the password variable inside the block shown below,
so JShell does not echo its value as a top-level variable:

```java
import javax.net.ssl.*;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.security.*;
import java.util.Arrays;

KeyStore trust = KeyStore.getInstance("PKCS12");
{
    char[] password = System.getenv("CLASSPULSE_TLS_TRUSTSTORE_PASSWORD").toCharArray();
    try (var input = Files.newInputStream(Path.of(System.getenv("CLASSPULSE_TLS_TRUSTSTORE")))) {
        trust.load(input, password);
    } finally {
        Arrays.fill(password, '\0');
    }
}
TrustManagerFactory tmf = TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm());
tmf.init(trust);
SSLContext tls = SSLContext.getInstance("TLS");
tls.init(null, tmf.getTrustManagers(), null);
try (var socket = (SSLSocket) tls.getSocketFactory().createSocket("localhost", 5005)) {
    socket.setSoTimeout(10000);
    var parameters = socket.getSSLParameters();
    parameters.setProtocols(new String[]{"TLSv1.3", "TLSv1.2"});
    parameters.setEndpointIdentificationAlgorithm("HTTPS");
    socket.setSSLParameters(parameters);
    socket.startHandshake();
    System.out.println("Verified " + socket.getSession().getProtocol() + " / " + socket.getSession().getCipherSuite());
    try (var writer = new BufferedWriter(new OutputStreamWriter(socket.getOutputStream(), StandardCharsets.UTF_8));
         var reader = new BufferedReader(new InputStreamReader(socket.getInputStream(), StandardCharsets.UTF_8))) {
        writer.write("Please explain the TLS handshake again.\n");
        writer.flush();
        System.out.println(reader.readLine());
    }
}
/exit
```

Expected client output includes:

```text
Verified TLSv1.3 / TLS_AES_256_GCM_SHA384
OK: Feedback received securely.
```

`TrustManagerFactory` verifies certificate trust. Endpoint identification with
`"HTTPS"` additionally verifies the server hostname during the handshake; the
setting works for this raw TLS protocol and does not send HTTP. See
[Java 21 SSLParameters](https://docs.oracle.com/en/java/javase/21/docs/api/java.base/javax/net/ssl/SSLParameters.html).
The synchronous [startHandshake() method](https://docs.oracle.com/en/java/javase/21/docs/api/java.base/javax/net/ssl/SSLSocket.html#startHandshake())
must succeed before the snippet sends feedback.

## 9. Evidence that this is TLS

- Run `mvn -B "-Dtest=SecureFeedbackServerTest,SecureFeedbackClientTest" test` for the module's real socket
  tests. They negotiate both TLS versions, verify trust and hostname checks,
  reject untrusted certificates/plain TCP, and check error recovery and cleanup.
  Test certificates and random test passwords are created temporarily by JDK
  keytool; no development keystore environment variables are needed for tests.
- Enable JSSE diagnostics on the server, then run the console client again:
  `java -Djavax.net.debug=ssl,handshake -cp target/classes com.classpulse.feedback.SecureFeedbackServer`.
  Observe the ClientHello, ServerHello, certificate exchange, negotiated TLS
  version, and Finished messages. Stop the existing server first to free 5005.
- A plain TCP client cannot complete that exchange. In a third PowerShell
  terminal, the following sends unencrypted bytes deliberately:

  ```powershell
  $plainClient = [System.Net.Sockets.TcpClient]::new('localhost', 5005)
  try {
      $plainBytes = [System.Text.Encoding]::UTF8.GetBytes("Plain TCP is not TLS`n")
      $plainClient.GetStream().Write($plainBytes, 0, $plainBytes.Length)
  } finally {
      $plainClient.Dispose()
  }
  ```

  The server reports a TLS connection failure and accepts the next valid client.
  The plaintext is not displayed as feedback and no successful confirmation is
  returned. The ordinary TCP client exists only to demonstrate rejection; the
  production listener is always an `SSLServerSocket`.
- Optional packet capture on port 5005 shows TLS records and encrypted
  application data. The negotiated session, certificate rejection tests, and
  plaintext rejection provide evidence beyond a port number or console label.

After stopping the demo, remove passwords from each PowerShell environment:

```powershell
Remove-Item Env:CLASSPULSE_TLS_KEYSTORE_PASSWORD -ErrorAction SilentlyContinue
Remove-Item Env:CLASSPULSE_TLS_TRUSTSTORE_PASSWORD -ErrorAction SilentlyContinue
```

Do not commit generated keystores, private keys, passwords, or environment files.
No commits or pushes are part of these implementation steps.
