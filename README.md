# classpulse-network-programming

**ClassPulse – Interactive Classroom Application** is a university Network Programming group project developed in Java. It provides a lightweight modular foundation for five core networking components: TCP Chat, UDP Reactions, Multithreaded Quiz, URL/DNS Resource Hub, and SSL/TLS Secure Feedback.

## Technology Requirements

- **Java:** JDK 21 (LTS)
- **Build Tool:** Apache Maven 3.9+
- **UI Toolkit:** Java Swing (standard JDK)
- **Networking:** Standard Java SE Networking APIs (`java.net`, `javax.net.ssl`)
- **Testing:** JUnit 5 (Jupiter)
- **Version Control:** Git

## How to Build the Project

Compile the project and run all unit tests:

```bash
mvn clean test
```

Package the compiled application into a runnable JAR:

```bash
mvn clean package
```

## Run the Unified ClassPulse Desktop Application

Run directly from compiled classes after `mvn compile`:

```bash
java -cp target/classes com.classpulse.launcher.ClassPulseApp
```

Or run the packaged JAR after `mvn package`:

```bash
java -jar target/classpulse-network-programming-1.0.0-SNAPSHOT.jar
```

The dashboard is the canonical entry point. It exposes every networking module without
replacing the modules' standalone entry points.

| Dashboard module | Network behavior | Launcher workflow |
|---|---|---|
| TCP Classroom Chat | Multi-client TCP broadcast on `5001/TCP` | Start the server, then open two or more chat clients. |
| UDP Live Reactions & Online Status | Peer-to-peer UDP datagrams on `5002/UDP` by default | Open a participant window for each peer; start each on an available local port and connect peers by host/port. |
| Multithreaded Live Quiz | Concurrent TCP participants on `5003/TCP` | Start the server, then open two or more quiz clients. |
| URL/DNS Learning Resource Hub | Real URI parsing, DNS lookup, and HTTP/HTTPS availability checks | Open the hub; it has no permanent listener and does not reserve port 5004. |
| SSL/TLS Secure Feedback | Certificate-validated TLS on `5005/TCP` | Load the TLS environment, start the TLS server, then open the feedback form. |

Server startup and shutdown run outside the Swing event thread. A second click cannot bind
a duplicate launcher-owned server, occupied ports produce an error dialog, and closing the
dashboard stops only servers it started. Closing a module window leaves the dashboard and
other modules running.

## TLS Setup

Secure Feedback requires local certificate material; certificate verification is never
disabled. On Windows, select JDK 21 and run the setup once outside the repository:

```powershell
.\src\main\java\com\classpulse\feedback\Setup-DevelopmentTls.ps1
. .\src\main\java\com\classpulse\feedback\Use-DevelopmentTls.ps1
mvn -B package
java -jar target\classpulse-network-programming-1.0.0-SNAPSHOT.jar
```

The environment loader must run in the same PowerShell process that launches ClassPulse.
The generated certificate covers `localhost` and `127.0.0.1`; use the detailed instructions
in `src/main/java/com/classpulse/feedback/README.md` for LAN certificates and verification.

## Demonstration and Shutdown

1. Start Chat and Quiz from their cards, then open two clients for each.
2. Open two Reactions windows. Use different local UDP ports (for example `5002` and `5006`)
   and connect each window to the other's port.
3. Open the Resource Hub and analyze a valid HTTPS URL, then an invalid URL.
4. With the TLS environment loaded, start Feedback, open its form, and submit a message to
   `localhost:5005`.
5. Use each card's **Stop Server** action before restarting a server. Closing the dashboard
   also releases launcher-owned ports.

If a server cannot start, check whether another application already owns its assigned port;
ClassPulse never terminates unrelated processes. If a client cannot connect, start the
matching server and confirm the host/port. UDP peers must use distinct local ports on one
computer. DNS/HTTP checks require outbound network access. TLS failures require the matching
truststore, an unexpired certificate, and a hostname present in its Subject Alternative Name.

The CP-07 suite verifies temporary CA-signed test certificates on Windows Temurin 21.0.12.1
using normal JSSE PKIX and HTTPS hostname validation. If a local handshake fails, verify the
active JDK, truststore path/password, certificate validity, and Subject Alternative Name.
Do not work around a failure with a trust-all manager or `jdk.security.allowNonCaAnchor`.

## CP-07 Final Verification

The final automated suite includes real localhost sockets for all five modules, including a
simultaneous five-module scenario with three concurrent quiz participants. Run the complete
quality gate with:

```bash
mvn -B clean verify
```

See [`docs/CP07_VERIFICATION.md`](docs/CP07_VERIFICATION.md) for clean-checkout steps,
automated coverage, troubleshooting, and the final Windows demonstration checklist. The
interactive GUI demonstration remains a separate manual acceptance step.

## Basic Repository Structure

```text
classpulse-network-programming/
├── .github/
│   ├── workflows/
│   │   └── build.yml
│   └── pull_request_template.md
├── docs/
│   └── ARCHITECTURE.md
├── src/
│   ├── main/
│   │   └── java/com/classpulse/
│   │       ├── launcher/
│   │       ├── common/
│   │       ├── chat/
│   │       ├── reactions/
│   │       ├── quiz/
│   │       ├── resources/
│   │       └── feedback/
│   └── test/
│       └── java/com/classpulse/
├── .gitignore
├── pom.xml
└── README.md
```
