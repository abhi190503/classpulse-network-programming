# ClassPulse TCP Classroom Chat

This module is independent of the other ClassPulse features and uses only Java's standard TCP and Swing APIs.

## Protocol

Connections use UTF-8, newline-delimited text over TCP. The tab character separates command fields.

- Client: `JOIN<TAB>username`, `MESSAGE<TAB>text`, or `QUIT`
- Server: `WELCOME<TAB>username`, `MESSAGE<TAB>username<TAB>text`, `SYSTEM<TAB>text`, or `ERROR<TAB>text`
- Usernames are 1-24 letters, numbers, dots, underscores, or hyphens.
- Messages must be non-empty, single-line text of at most 1,000 characters.

## Run

Build the project from the repository root:

```powershell
mvn -B clean package
```

Start the server on the assigned TCP port 5001:

```powershell
java -cp target/classes com.classpulse.chat.ChatServer
```

Start one Swing client per participant (repeat in separate terminals):

```powershell
java -cp target/classes com.classpulse.chat.ChatClientUI
```

The server accepts an optional port argument. In each client, enter the hostname, matching port, and a unique username before selecting **Connect**.

## Three-client demonstration

1. Start one server and three clients named `Alice`, `Bob`, and `Carol`.
2. Send a message from Alice and observe it in all three windows.
3. Reply from Bob and observe the reply in all three windows.
4. Disconnect Carol; Alice and Bob receive a leave notice and can continue chatting.
5. Stop the server; remaining clients report that the connection closed without freezing their interfaces.
