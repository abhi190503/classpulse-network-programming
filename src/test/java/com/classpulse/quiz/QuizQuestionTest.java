package com.classpulse.quiz;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class QuizQuestionTest {

    @Test
    void testValidQuestionCreation() {
        QuizQuestion q = new QuizQuestion(1, "What is TCP?", List.of("UDP", "TCP", "ICMP", "IP"), 1, "Explanation");
        assertEquals(1, q.getId());
        assertEquals("What is TCP?", q.getQuestionText());
        assertEquals(4, q.getOptions().size());
        assertEquals(1, q.getCorrectOptionIndex());
        assertEquals("Explanation", q.getExplanation());
        assertTrue(q.isCorrect(1));
        assertFalse(q.isCorrect(0));
        assertFalse(q.isCorrect(2));
    }

    @Test
    void testInvalidQuestionId() {
        assertThrows(IllegalArgumentException.class, () ->
                new QuizQuestion(0, "Test", List.of("A", "B"), 0, ""));
        assertThrows(IllegalArgumentException.class, () ->
                new QuizQuestion(-5, "Test", List.of("A", "B"), 0, ""));
    }

    @Test
    void testBlankOrNullQuestionText() {
        assertThrows(NullPointerException.class, () ->
                new QuizQuestion(1, null, List.of("A", "B"), 0, ""));
        assertThrows(IllegalArgumentException.class, () ->
                new QuizQuestion(1, "   ", List.of("A", "B"), 0, ""));
    }

    @Test
    void testOptionsValidation() {
        assertThrows(NullPointerException.class, () ->
                new QuizQuestion(1, "Valid", null, 0, ""));
        assertThrows(IllegalArgumentException.class, () ->
                new QuizQuestion(1, "Valid", List.of("Only One"), 0, ""));
        assertThrows(IllegalArgumentException.class, () ->
                new QuizQuestion(1, "Valid", List.of("A", "   "), 0, ""));
    }

    @Test
    void testCorrectIndexBounds() {
        assertThrows(IllegalArgumentException.class, () ->
                new QuizQuestion(1, "Valid", List.of("A", "B"), -1, ""));
        assertThrows(IllegalArgumentException.class, () ->
                new QuizQuestion(1, "Valid", List.of("A", "B"), 2, ""));
    }

    @Test
    void testEqualsAndHashCode() {
        QuizQuestion q1 = new QuizQuestion(1, "Same", List.of("A", "B"), 0, "Exp");
        QuizQuestion q2 = new QuizQuestion(1, "Same", List.of("A", "B"), 0, "Exp");
        QuizQuestion q3 = new QuizQuestion(2, "Diff", List.of("A", "B"), 0, "Exp");

        assertEquals(q1, q2);
        assertEquals(q1.hashCode(), q2.hashCode());
        assertNotEquals(q1, q3);
        assertNotNull(q1.toString());
    }
}
