package com.classpulse.quiz;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.StringReader;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class QuizProtocolTest {

    @Test
    void testUsernameValidation() {
        assertEquals("Alice", QuizProtocol.validateUsername("Alice"));
        assertEquals("user_123.test-v", QuizProtocol.validateUsername("  user_123.test-v  "));

        assertThrows(NullPointerException.class, () -> QuizProtocol.validateUsername(null));
        assertThrows(IllegalArgumentException.class, () -> QuizProtocol.validateUsername(""));
        assertThrows(IllegalArgumentException.class, () -> QuizProtocol.validateUsername("   "));
        assertThrows(IllegalArgumentException.class, () -> QuizProtocol.validateUsername("User With Spaces"));
        assertThrows(IllegalArgumentException.class, () -> QuizProtocol.validateUsername("toolongname_toolongname_toolongname"));
        assertThrows(IllegalArgumentException.class, () -> QuizProtocol.validateUsername("@badchar"));
    }

    @Test
    void testFormatCommands() {
        assertEquals("JOIN\tBob", QuizProtocol.formatJoin("Bob"));
        assertEquals("ANSWER\t2\t1", QuizProtocol.formatAnswer(2, 1));
        assertEquals("QUIT", QuizProtocol.formatQuit());

        assertThrows(IllegalArgumentException.class, () -> QuizProtocol.formatAnswer(0, 1));
        assertThrows(IllegalArgumentException.class, () -> QuizProtocol.formatAnswer(1, -1));
    }

    @Test
    void testFormatMessages() {
        assertEquals("WELCOME\tAlice\t5", QuizProtocol.formatWelcome("Alice", 5));

        QuizQuestion q = new QuizQuestion(1, "What is IP?", List.of("A", "B", "C", "D"), 0, "");
        String formattedQ = QuizProtocol.formatQuestion(q, 5);
        assertTrue(formattedQ.startsWith("QUESTION\t1\t5\tWhat is IP?\tA\tB\tC\tD"));

        String res = QuizProtocol.formatResult(1, true, 0, 10, 10);
        assertEquals("RESULT\t1\tCORRECT\t0\t10\t10", res);

        String err = QuizProtocol.formatError("Something broke");
        assertEquals("ERROR\tSomething broke", err);

        String sys = QuizProtocol.formatSystem("New player");
        assertEquals("SYSTEM\tNew player", sys);

        String over = QuizProtocol.formatQuizOver("All done");
        assertEquals("QUIZ_OVER\tAll done", over);
    }

    @Test
    void testLeaderboardFormattingAndParsing() {
        List<QuizLeaderboardEntry> list = List.of(
                new QuizLeaderboardEntry("Alice", 30, 3, 3),
                new QuizLeaderboardEntry("Bob", 20, 2, 3, false),
                new QuizLeaderboardEntry("Charlie", 10, 1, 2)
        );

        String formatted = QuizProtocol.formatLeaderboard(list);
        assertEquals("LEADERBOARD\tAlice:30:3:3:ONLINE;Bob:20:2:3:LEFT;Charlie:10:1:2:ONLINE", formatted);

        List<QuizLeaderboardEntry> parsed = QuizProtocol.parseLeaderboard(
                "Alice:30:3:3:ONLINE;Bob:20:2:3:LEFT;Charlie:10:1:2:ONLINE");
        assertEquals(3, parsed.size());
        assertEquals("Alice", parsed.get(0).getUsername());
        assertEquals(30, parsed.get(0).getScore());
        assertEquals("Bob", parsed.get(1).getUsername());
        assertFalse(parsed.get(1).isConnected());
        assertEquals("Charlie", parsed.get(2).getUsername());

        // Four-field entries from older clients remain compatible and are treated as online.
        assertTrue(QuizProtocol.parseLeaderboard("Legacy:5:1:1").get(0).isConnected());

        // Empty and malformed handling
        assertTrue(QuizProtocol.parseLeaderboard("").isEmpty());
        assertTrue(QuizProtocol.parseLeaderboard(null).isEmpty());
        List<QuizLeaderboardEntry> malformed = QuizProtocol.parseLeaderboard("bad:entry;Alice:10:1:1");
        assertEquals(1, malformed.size());
        assertEquals("Alice", malformed.get(0).getUsername());
    }

    @Test
    void testReadLine() throws IOException {
        String input = "Line1\nLine2\r\nLine3";
        StringReader reader = new StringReader(input);

        assertEquals("Line1", QuizProtocol.readLine(reader));
        assertEquals("Line2", QuizProtocol.readLine(reader));
        assertEquals("Line3", QuizProtocol.readLine(reader));
        assertNull(QuizProtocol.readLine(reader));
    }

    @Test
    void testReadLineExceedingLength() {
        String longLine = "A".repeat(QuizProtocol.MAX_PROTOCOL_LINE_LENGTH + 5) + "\n";
        StringReader reader = new StringReader(longLine);

        assertThrows(IOException.class, () -> QuizProtocol.readLine(reader));
    }
}
