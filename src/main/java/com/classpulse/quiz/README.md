# ClassPulse Multithreaded Live Quiz

This module implements a complete, network-based multiplayer quiz application using Java standard multithreading and TCP socket networking APIs (`java.net.ServerSocket`, `java.net.Socket`, `java.util.concurrent.ExecutorService`, and `java.util.concurrent.atomic.AtomicInteger`).

The module operates completely independently of other ClassPulse modules and adheres strictly to `docs/ARCHITECTURE.md`.

---

## 1. Networking & Multithreading Architecture

- **Concurrent Client Handling:** The `QuizServer` binds to TCP port **5003** (or port `0` for automated testing). It utilizes a dedicated single-threaded accept executor paired with an `ExecutorService` worker thread pool to handle multiple student socket connections concurrently without blocking the accept loop or other participants.
- **Thread-Safe Scoring:** Player scores, correct answer tallies, and completed question counts are managed using `ConcurrentHashMap` and `AtomicInteger`. When multiple clients submit answers at the exact same millisecond, all score increments are performed atomically via lock-free CAS operations, eliminating race conditions.
- **Idempotent Submissions:** Duplicate submissions for the same question by a single client are rejected via atomic set operations (`ConcurrentHashMap.newKeySet()`).
- **Disconnection Resilience:** If an active participant abruptly disconnects or times out, their socket is closed without disturbing other participants. Their session score remains in the leaderboard and is explicitly marked `left`.
- **EDT Safety in Swing:** The `QuizUI` offloads all network I/O from the Swing Event Dispatch Thread (EDT) using background worker threads, and all UI modifications are dispatched safely via `SwingUtilities.invokeLater`.

---

## 2. Protocol Specification

Communication is UTF-8 newline-delimited text over TCP. Fields are separated by tabs (`\t`):

### Client to Server Commands
| Command | Format | Description |
|---|---|---|
| `JOIN` | `JOIN\t<username>` | Registers the player name and enters the quiz. |
| `ANSWER` | `ANSWER\t<questionId>\t<optionIndex>` | Submits the chosen option index (0-based) for the specified question. |
| `QUIT` | `QUIT` | Gracefully leaves the quiz session. |

### Server to Client Messages
| Message | Format | Description |
|---|---|---|
| `WELCOME` | `WELCOME\t<username>\t<totalQuestions>` | Acknowledges registration and states total question count. |
| `QUESTION` | `QUESTION\t<id>\t<total>\t<text>\t<opt0>\t<opt1>...` | Delivers question text and options to the client. |
| `RESULT` | `RESULT\t<id>\t<CORRECT\|INCORRECT>\t<correctIdx>\t<earnedPts>\t<totalScore>` | Grades the answer and reports updated score. |
| `LEADERBOARD` | `LEADERBOARD\t<user:score:correct:total:ONLINE\|LEFT>;...` | Broadcasts sorted session scores and current connection state. Four-field entries remain readable for compatibility. |
| `QUIZ_OVER` | `QUIZ_OVER\t<summaryMessage>` | Sent when all questions in the bank have been completed. |
| `SYSTEM` | `SYSTEM\t<message>` | General status notice (e.g., players joining or leaving). |
| `ERROR` | `ERROR\t<errorMessage>` | Error notification sent to the client. |

---

## 3. How to Build and Run

### Step 1: Compile and Package
From the repository root:
```powershell
mvn clean package
```

### Step 2: Start the Quiz Server
Start the standalone server on assigned TCP port 5003:
```powershell
java -cp target/classes com.classpulse.quiz.QuizServer
```
*(Optional: pass a custom port as an argument: `java -cp target/classes com.classpulse.quiz.QuizServer 5003`)*

### Step 3: Launch Participant Swing Clients
Launch one GUI client per participant in separate terminals:
```powershell
java -cp target/classes com.classpulse.quiz.QuizUI
```

---

## 4. Live Multi-Client Demonstration Guide

1. **Start the Server:** Launch `QuizServer` in terminal 1. It reports: `Listening on TCP port: 5003`.
2. **Launch Three Clients:** In three separate terminal windows, launch `QuizUI`.
3. **Connect Players:** 
   - Window 1: Enter Name `Alice`, click **Join Quiz**.
   - Window 2: Enter Name `Bob`, click **Join Quiz**.
   - Window 3: Enter Name `Charlie`, click **Join Quiz**.
4. **Observe Real-Time Announcements:** All three windows display notices as each player joins.
5. **Answer Questions Concurrently:**
   - Alice, Bob, and Charlie select their choices on Question #1 and click **Submit Answer**.
   - Each player receives immediate grading feedback (`✓ Correct! +10 points` or `✗ Incorrect!`).
   - The **Session Leaderboard** in all three windows updates simultaneously, showing rankings and whether each participant is online or has left.
6. **Simulate Participant Disconnection:**
   - In Charlie's window, click **Leave** (or close the window).
   - Observe that Alice and Bob receive a system notice, Charlie's retained score is marked `[left]`, and the remaining players continue without interruption.
7. **Complete Quiz:**
   - Answer all questions through Question #5 to observe the final summary and completed leaderboard.
