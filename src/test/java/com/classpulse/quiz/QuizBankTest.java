package com.classpulse.quiz;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class QuizBankTest {

    @Test
    void testDefaultQuestions() {
        List<QuizQuestion> questions = QuizBank.defaultQuestions();
        assertNotNull(questions);
        assertEquals(5, questions.size());

        for (int i = 0; i < questions.size(); i++) {
            QuizQuestion q = questions.get(i);
            assertEquals(i + 1, q.getId());
            assertFalse(q.getQuestionText().isBlank());
            assertTrue(q.getOptions().size() >= 2);
            assertTrue(q.getCorrectOptionIndex() >= 0 && q.getCorrectOptionIndex() < q.getOptions().size());
            assertTrue(q.isCorrect(q.getCorrectOptionIndex()));
        }

        assertThrows(UnsupportedOperationException.class, () ->
                questions.add(new QuizQuestion(6, "Extra", List.of("A", "B"), 0, "")));
    }
}
