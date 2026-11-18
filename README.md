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

## How to Run the Initial Entry Point

Run directly from compiled classes after `mvn compile`:

```bash
java -cp target/classes com.classpulse.launcher.ClassPulseApp
```

Or run the packaged JAR after `mvn package`:

```bash
java -jar target/classpulse-network-programming-1.0.0-SNAPSHOT.jar
```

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
