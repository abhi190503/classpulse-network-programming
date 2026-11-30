# CP-07 Final Verification

This guide separates repeatable automated verification from the final interactive Windows
demonstration. Automated tests use ephemeral ports to avoid collisions while production
defaults remain `5001/TCP`, `5002/UDP`, `5003/TCP`, and `5005/TLS-TCP`. The Resource Hub
uses outbound DNS and HTTP(S) and owns no permanent listener.

## Clean build

Requirements: JDK 21 and Maven 3.9 or newer.

```powershell
git clone https://github.com/abhi190503/classpulse-network-programming.git
cd classpulse-network-programming
git switch test/classpulse-final-verification
java -version
mvn -version
mvn -B clean verify
java -jar target\classpulse-network-programming-1.0.0-SNAPSHOT.jar
```

The JAR command opens the dashboard only when a desktop environment is available. In a
headless environment it exits cleanly with an explanatory message.

## Automated end-to-end coverage

- Chat uses real TCP sockets for three participants, bidirectional broadcasts, duplicate
  names, abrupt/graceful disconnects, shutdown, port release, and restart.
- Reactions uses real UDP datagrams for discovery, heartbeat presence, reactions, graceful
  leave, deterministic expiry, malformed packets, socket shutdown, unique broadcast
  destinations, repeated clicks, manual/discovered peer overlap, and reconnect-safe listeners.
- Quiz uses real TCP sockets for three and five concurrent participants, synchronized answer
  submission, isolated scores, duplicate-answer protection, disconnect isolation, and cleanup.
- Resources uses Java URI/URL/DNS APIs and a local HTTP server for success, redirects, 404/500,
  HEAD-to-GET fallback, refusal, timeout, IPv4/IPv6 parsing, and validation failures.
- Feedback uses real JSSE sockets and generated CA-signed test identities for TLS 1.2/1.3,
  encrypted submission, hostname and chain verification, untrusted/wrong-host/expired
  certificate rejection, plaintext rejection, timeouts, refusal, shutdown, and port release.
- `ClassPulseEndToEndTest` keeps all five networking stacks active simultaneously and verifies
  actual traffic through each, including three concurrent quiz answers.
- Launcher tests verify all five cards/action mappings, event-dispatch-thread construction,
  nonblocking server controls, repeated starts, occupied ports, shutdown, and restart.

The mandatory suite has no public-internet dependency. Local loopback DNS and local HTTP
servers make the Resource Hub checks deterministic.

## Windows interactive demonstration (pending user acceptance)

1. In PowerShell, prepare development TLS once outside the repository and load its environment:

   ```powershell
   .\src\main\java\com\classpulse\feedback\Setup-DevelopmentTls.ps1
   . .\src\main\java\com\classpulse\feedback\Use-DevelopmentTls.ps1
   mvn -B clean package
   java -jar target\classpulse-network-programming-1.0.0-SNAPSHOT.jar
   ```

2. Confirm the dashboard shows all five cards and their correct endpoints.
3. Start Chat, open Alice, Bob, and Carol, exchange messages in both directions, close Carol,
   and confirm Alice and Bob continue. Stop and restart Chat.
4. Open two Reactions windows. Bind them to different local ports (for example 5002 and 5006),
   add each peer's `127.0.0.1` endpoint, click one reaction once, and confirm exactly one remote
   feed entry. Click it twice more and confirm two additional entries. Confirm online/leave state.
5. Start Quiz, open three clients with unique names, and inspect Join Quiz, Leave, and Submit
   Answer before connecting, after joining, after selecting an answer, after submission, and
   after leaving. Confirm every label stays legible. Submit answers, close one client, confirm
   its retained score is marked `[left]`, and continue with the other two. Restart Quiz.
6. Open Resource Hub. Check a valid URL such as `https://example.com/path?q=class#result`, an
   invalid value such as `not a url`, and an unavailable local URL such as
   `http://127.0.0.1:1/`. Public URL checks require internet access; automated tests do not.
7. Start TLS Feedback, open the form, submit a message to `localhost:5005`, and confirm the
   secure acknowledgement. A deliberately wrong truststore must produce a handshake error.
8. Keep Chat, Reactions, Quiz, and Feedback active while running a Resource Hub check. Confirm
   one module's failure or closed client does not stop the others.
9. Stop every server, close the dashboard, reopen it, and start the servers again to confirm
   cleanup and port release.

Do not record the manual stage as passed until these visible interactions have been performed.

## Avoiding a stale JAR on Windows

Close only the ClassPulse windows and servers you started. Do not terminate unrelated Java
processes. From the repository root, verify the branch and rebuild before every visual pass:

```powershell
git branch --show-current
mvn -B clean package
Get-Item .\target\classpulse-network-programming-1.0.0-SNAPSHOT.jar |
    Select-Object FullName, Length, LastWriteTime
java -jar .\target\classpulse-network-programming-1.0.0-SNAPSHOT.jar
```

The `clean` phase removes prior compiled classes, and the displayed timestamp confirms which
artifact is being launched.

## Troubleshooting

- **Port already in use:** stop the ClassPulse instance that owns it or choose another peer
  port. ClassPulse does not terminate unrelated processes.
- **Connection refused/server unavailable:** start the matching server and verify host, port,
  firewall, and that TCP/UDP was selected correctly.
- **UDP peer not visible:** use distinct local ports, add both peer endpoints, and wait for the
  next heartbeat; UDP intentionally provides no delivery guarantee.
- **Quiz disconnect:** reconnect with a unique name after confirming the server is running.
- **DNS/HTTP timeout:** verify connectivity and proxy/firewall settings. Use the automated local
  HTTP tests when offline.
- **TLS handshake/truststore failure:** reload the environment in the same PowerShell process,
  check password/path, certificate dates and SAN, and regenerate development material if it is
  expired. Never disable validation or import an interception certificate.
- **Avast interception:** retain only the previously configured scoped Avast exception for the
  ClassPulse development process/localhost path; do not add Avast certificates to ClassPulse.
