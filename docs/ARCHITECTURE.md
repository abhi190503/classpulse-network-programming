# ClassPulse Architecture & Module Conventions

**ClassPulse** is a five-member university Network Programming project built with Java 21, Maven, Java Swing, and standard Java networking APIs.

---

## 1. Independent Feature Modules

The application is structured around five independent feature modules, each demonstrating a core Java Network Programming concept:

| Module | Package | Networking Concept | Default Local Port | Protocol / API Focus |
|---|---|---|---|---|
| **chat** | `com.classpulse.chat` | TCP Socket Programming | `5001` (TCP) | `java.net.ServerSocket`, `java.net.Socket` |
| **reactions** | `com.classpulse.reactions` | UDP Programming | `5002` (UDP) | `java.net.DatagramSocket`, `java.net.DatagramPacket` |
| **quiz** | `com.classpulse.quiz` | Multithreading | `5003` (TCP) | Concurrent client handling, `java.util.concurrent`, `ServerSocket` |
| **resources** | `com.classpulse.resources` | URL and DNS | `5004` (TCP/HTTP, optional local test) | `java.net.URI`, `java.net.URL`, `java.net.InetAddress` |
| **feedback** | `com.classpulse.feedback` | SSL/TLS Secure Networking | `5005` (TLS/TCP) | `javax.net.ssl.SSLServerSocket`, `javax.net.ssl.SSLSocket` |

### Shared Foundation Packages

| Package | Purpose |
|---|---|
| `com.classpulse.launcher` | Application entry point (`ClassPulseApp`). Modify only when integrating completed modules. |
| `com.classpulse.common` | Shared constants or lightweight utilities agreed upon by the team. Keep minimal to avoid merge conflicts. |

---

## 2. Module Independence Rules

To ensure five team members can develop, test, and merge their work without blocking one another, every module must adhere to the following rules:

1. **Dedicated Package:** All production classes for a module must reside inside its own package (`com.classpulse.<module>`), and its unit tests must reside in `src/test/java/com/classpulse/<module>/`.
2. **Self-Contained Networking:** Each module implements and manages its own client/server or network operations using standard Java SE APIs.
3. **Independent Testability:** Every module must be runnable and testable on its own via JUnit 5 or a standalone `main`/Swing harness inside its package without requiring other feature modules to be running.
4. **Zero Cross-Module Dependencies:** A feature module (`chat`, `reactions`, `quiz`, `resources`, `feedback`) must **never** import classes from another feature module.
5. **Unified Build Configuration:** All modules share the root Java 21 and Maven configuration in `pom.xml`. Do not introduce Spring Boot, databases, or external third-party networking libraries.
6. **Non-Overlapping Ports:** Each module must bind only to its assigned default port (or use ephemeral ports `0` during automated JUnit tests).
7. **Strict File Ownership:** Team members must only create or modify files within their assigned module package (`src/main/java/com/classpulse/<module>/` and `src/test/java/com/classpulse/<module>/`). Shared files (`pom.xml`, `launcher`, `common`) require team coordination before modification.
8. **Foundation Compatibility:** All code must compile cleanly under `mvn clean test` with Java 21.

---

## 3. Package Naming Conventions

- Root package: `com.classpulse`
- Feature module packages:
  - `com.classpulse.chat`
  - `com.classpulse.reactions`
  - `com.classpulse.quiz`
  - `com.classpulse.resources`
  - `com.classpulse.feedback`
- Shared packages:
  - `com.classpulse.launcher`
  - `com.classpulse.common`

---

## 4. Port Allocation Convention

| Port | Transport | Assigned Module | Notes |
|---|---|---|---|
| `5001` | TCP | `chat` | Classroom text chat server/client |
| `5002` | UDP | `reactions` | Fast lightweight classroom reaction datagrams |
| `5003` | TCP | `quiz` | Multithreaded live quiz session server |
| `5004` | TCP | `resources` | Reserved for local resource verification if needed (primarily uses DNS/`InetAddress` & `URI`/`URL`) |
| `5005` | TCP (SSL/TLS) | `feedback` | Encrypted student feedback submission |

> **Testing Note:** Automated JUnit tests executed during GitHub Actions CI should prefer binding to port `0` (OS-assigned ephemeral port) or mocking where appropriate so tests remain deterministic and free of port collisions.

---

## 5. Safe Integration Principles

- **Branch from `main`:** Always create feature branches from the latest `main` branch.
- **Keep `main` Stable:** Direct pushes to `main` are blocked. All changes must go through a Pull Request.
- **Automated CI Verification:** Every Pull Request targeting `main` automatically runs the `build` GitHub Actions workflow (`mvn -B clean test` on Java 21).
- **Peer Review:** At least one approving review from a teammate is required before merging into `main`.
- **Single-Module Scope:** Keep each Pull Request focused on a single module so reviews are clear and merge conflicts are prevented.

---

## 6. Unified Launcher Lifecycle

`com.classpulse.launcher.ClassPulseApp` is the canonical Swing entry point. The launcher
opens the modules through their existing public UI and server APIs:

- Chat and Quiz expose explicit launcher-owned server start/stop controls plus repeatable
  client-window actions.
- Reactions opens independent peer windows; each window owns and closes its UDP socket.
- Resources opens its outbound URL/DNS/HTTP analyzer and does not create a port 5004 listener.
- Feedback starts a real `SSLServerSocket` only when the required keystore environment is
  available, while its client continues to use the dedicated certificate truststore.

Potentially blocking server and network setup stays off the Swing event dispatch thread.
The launcher reuses an already-running server it owns, reports port binding failures, and
closes owned servers when the dashboard exits. Standalone module commands remain supported.
