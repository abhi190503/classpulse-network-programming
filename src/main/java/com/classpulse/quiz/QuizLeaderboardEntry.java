package com.classpulse.quiz;

import java.util.Objects;

/**
 * Immutable entry representing a player's standing on the quiz leaderboard.
 */
public final class QuizLeaderboardEntry implements Comparable<QuizLeaderboardEntry> {

    private final String username;
    private final int score;
    private final int correctAnswers;
    private final int totalAnswered;

    public QuizLeaderboardEntry(String username, int score, int correctAnswers, int totalAnswered) {
        this.username = Objects.requireNonNull(username, "Username cannot be null").trim();
        this.score = score;
        this.correctAnswers = correctAnswers;
        this.totalAnswered = totalAnswered;
    }

    public String getUsername() {
        return username;
    }

    public int getScore() {
        return score;
    }

    public int getCorrectAnswers() {
        return correctAnswers;
    }

    public int getTotalAnswered() {
        return totalAnswered;
    }

    @Override
    public int compareTo(QuizLeaderboardEntry other) {
        // Higher score first
        int scoreCompare = Integer.compare(other.score, this.score);
        if (scoreCompare != 0) {
            return scoreCompare;
        }
        // Higher correct answers count next
        int correctCompare = Integer.compare(other.correctAnswers, this.correctAnswers);
        if (correctCompare != 0) {
            return correctCompare;
        }
        // Alphabetical tie-breaker
        return this.username.compareToIgnoreCase(other.username);
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) return true;
        if (!(o instanceof QuizLeaderboardEntry that)) return false;
        return score == that.score &&
                correctAnswers == that.correctAnswers &&
                totalAnswered == that.totalAnswered &&
                username.equalsIgnoreCase(that.username);
    }

    @Override
    public int hashCode() {
        return Objects.hash(username.toLowerCase(), score, correctAnswers, totalAnswered);
    }

    @Override
    public String toString() {
        return username + " (" + score + " pts, " + correctAnswers + "/" + totalAnswered + " correct)";
    }
}
