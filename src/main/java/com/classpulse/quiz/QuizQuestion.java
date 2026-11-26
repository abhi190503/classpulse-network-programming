package com.classpulse.quiz;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Objects;

/**
 * Immutable representation of a single multiple-choice quiz question.
 */
public final class QuizQuestion {

    private final int id;
    private final String questionText;
    private final List<String> options;
    private final int correctOptionIndex;
    private final String explanation;

    public QuizQuestion(int id, String questionText, List<String> options, int correctOptionIndex, String explanation) {
        if (id <= 0) {
            throw new IllegalArgumentException("Question ID must be positive: " + id);
        }
        this.id = id;
        this.questionText = Objects.requireNonNull(questionText, "Question text cannot be null").trim();
        if (this.questionText.isEmpty()) {
            throw new IllegalArgumentException("Question text cannot be blank");
        }
        Objects.requireNonNull(options, "Options list cannot be null");
        if (options.size() < 2) {
            throw new IllegalArgumentException("Question must have at least 2 options");
        }
        List<String> trimmedOptions = new ArrayList<>(options.size());
        for (String opt : options) {
            String trimmed = Objects.requireNonNull(opt, "Option item cannot be null").trim();
            if (trimmed.isEmpty()) {
                throw new IllegalArgumentException("Option text cannot be blank");
            }
            trimmedOptions.add(trimmed);
        }
        this.options = Collections.unmodifiableList(trimmedOptions);
        if (correctOptionIndex < 0 || correctOptionIndex >= this.options.size()) {
            throw new IllegalArgumentException("Invalid correct option index: " + correctOptionIndex);
        }
        this.correctOptionIndex = correctOptionIndex;
        this.explanation = explanation == null ? "" : explanation.trim();
    }

    public int getId() {
        return id;
    }

    public String getQuestionText() {
        return questionText;
    }

    public List<String> getOptions() {
        return options;
    }

    public int getCorrectOptionIndex() {
        return correctOptionIndex;
    }

    public String getExplanation() {
        return explanation;
    }

    public boolean isCorrect(int optionIndex) {
        return optionIndex == correctOptionIndex;
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) return true;
        if (!(o instanceof QuizQuestion that)) return false;
        return id == that.id &&
                correctOptionIndex == that.correctOptionIndex &&
                questionText.equals(that.questionText) &&
                options.equals(that.options);
    }

    @Override
    public int hashCode() {
        return Objects.hash(id, questionText, options, correctOptionIndex);
    }

    @Override
    public String toString() {
        return "QuizQuestion{" +
                "id=" + id +
                ", questionText='" + questionText + '\'' +
                ", optionsCount=" + options.size() +
                ", correctOptionIndex=" + correctOptionIndex +
                '}';
    }
}
