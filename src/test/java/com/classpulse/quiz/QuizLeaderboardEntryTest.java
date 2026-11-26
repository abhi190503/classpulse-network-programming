package com.classpulse.quiz;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class QuizLeaderboardEntryTest {

    @Test
    void testRankingComparison() {
        QuizLeaderboardEntry e1 = new QuizLeaderboardEntry("Alice", 30, 3, 3);
        QuizLeaderboardEntry e2 = new QuizLeaderboardEntry("Bob", 20, 2, 3);
        QuizLeaderboardEntry e3 = new QuizLeaderboardEntry("Charlie", 20, 3, 3); // tie on score, more correct answers
        QuizLeaderboardEntry e4 = new QuizLeaderboardEntry("Aaron", 20, 2, 3); // tie on score and correct, name Aaron < Bob

        List<QuizLeaderboardEntry> list = new ArrayList<>(List.of(e2, e1, e3, e4));
        Collections.sort(list);

        assertEquals("Alice", list.get(0).getUsername());    // 30 pts
        assertEquals("Charlie", list.get(1).getUsername());  // 20 pts, 3 correct
        assertEquals("Aaron", list.get(2).getUsername());    // 20 pts, 2 correct, 'A'
        assertEquals("Bob", list.get(3).getUsername());      // 20 pts, 2 correct, 'B'
    }

    @Test
    void testEqualsAndToString() {
        QuizLeaderboardEntry e1 = new QuizLeaderboardEntry("Alice", 10, 1, 1);
        QuizLeaderboardEntry e2 = new QuizLeaderboardEntry("alice", 10, 1, 1);
        assertEquals(e1, e2);
        assertEquals(e1.hashCode(), e2.hashCode());
        assertTrue(e1.toString().contains("Alice"));
        assertTrue(e1.toString().contains("10 pts"));
    }
}
