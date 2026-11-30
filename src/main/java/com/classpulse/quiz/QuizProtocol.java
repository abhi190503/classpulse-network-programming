package com.classpulse.quiz;

import java.io.IOException;
import java.io.Reader;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Objects;
import java.util.regex.Pattern;

/**
 * Protocol framing, validation, and parsing rules for the ClassPulse Multithreaded Quiz.
 *
 * <p>Communication is UTF-8 text delimited by newlines (LF or CRLF).
 * Fields within a protocol line are separated by tab characters ({@code \t}).</p>
 */
public final class QuizProtocol {

    public static final int MAX_USERNAME_LENGTH = 24;
    public static final int MAX_PROTOCOL_LINE_LENGTH = 4096;

    // Client -> Server command prefixes
    public static final String CMD_JOIN = "JOIN\t";
    public static final String CMD_ANSWER = "ANSWER\t";
    public static final String CMD_QUIT = "QUIT";

    // Server -> Client message prefixes
    public static final String MSG_WELCOME = "WELCOME\t";
    public static final String MSG_QUESTION = "QUESTION\t";
    public static final String MSG_RESULT = "RESULT\t";
    public static final String MSG_LEADERBOARD = "LEADERBOARD\t";
    public static final String MSG_QUIZ_OVER = "QUIZ_OVER\t";
    public static final String MSG_SYSTEM = "SYSTEM\t";
    public static final String MSG_ERROR = "ERROR\t";

    private static final Pattern USERNAME_PATTERN = Pattern.compile("[A-Za-z0-9][A-Za-z0-9_.-]{0,23}");

    private QuizProtocol() {
        // Utility class
    }

    public static String validateUsername(String username) {
        String value = Objects.requireNonNull(username, "Username is required").trim();
        if (value.isEmpty()) {
            throw new IllegalArgumentException("Username cannot be empty");
        }
        if (!USERNAME_PATTERN.matcher(value).matches()) {
            throw new IllegalArgumentException(
                    "Username must be 1-24 characters containing only letters, numbers, dot, underscore, or hyphen");
        }
        return value;
    }

    public static String formatJoin(String username) {
        return CMD_JOIN + validateUsername(username);
    }

    public static String formatAnswer(int questionId, int selectedOptionIndex) {
        if (questionId <= 0) {
            throw new IllegalArgumentException("Question ID must be positive: " + questionId);
        }
        if (selectedOptionIndex < 0) {
            throw new IllegalArgumentException("Selected option index cannot be negative: " + selectedOptionIndex);
        }
        return CMD_ANSWER + questionId + "\t" + selectedOptionIndex;
    }

    public static String formatQuit() {
        return CMD_QUIT;
    }

    public static String formatWelcome(String username, int totalQuestions) {
        return MSG_WELCOME + username + "\t" + totalQuestions;
    }

    public static String formatQuestion(QuizQuestion q, int totalQuestions) {
        StringBuilder sb = new StringBuilder();
        sb.append(MSG_QUESTION)
          .append(q.getId()).append('\t')
          .append(totalQuestions).append('\t')
          .append(q.getQuestionText().replace('\t', ' '));
        for (String opt : q.getOptions()) {
            sb.append('\t').append(opt.replace('\t', ' '));
        }
        return sb.toString();
    }

    public static String formatResult(int questionId, boolean correct, int correctOptionIndex, int earnedPoints, int totalScore) {
        return MSG_RESULT + questionId + "\t" + (correct ? "CORRECT" : "INCORRECT") + "\t"
                + correctOptionIndex + "\t" + earnedPoints + "\t" + totalScore;
    }

    public static String formatLeaderboard(List<QuizLeaderboardEntry> entries) {
        StringBuilder sb = new StringBuilder(MSG_LEADERBOARD);
        for (int i = 0; i < entries.size(); i++) {
            if (i > 0) {
                sb.append(';');
            }
            QuizLeaderboardEntry entry = entries.get(i);
            sb.append(entry.getUsername()).append(':')
              .append(entry.getScore()).append(':')
              .append(entry.getCorrectAnswers()).append(':')
              .append(entry.getTotalAnswered()).append(':')
              .append(entry.isConnected() ? "ONLINE" : "LEFT");
        }
        return sb.toString();
    }

    public static List<QuizLeaderboardEntry> parseLeaderboard(String leaderboardPayload) {
        if (leaderboardPayload == null || leaderboardPayload.trim().isEmpty()) {
            return Collections.emptyList();
        }
        List<QuizLeaderboardEntry> list = new ArrayList<>();
        String[] items = leaderboardPayload.split(";");
        for (String item : items) {
            String[] parts = item.split(":");
            if (parts.length >= 4) {
                try {
                    String user = parts[0];
                    int score = Integer.parseInt(parts[1]);
                    int correct = Integer.parseInt(parts[2]);
                    int total = Integer.parseInt(parts[3]);
                    boolean connected = parts.length < 5 || !"LEFT".equalsIgnoreCase(parts[4]);
                    list.add(new QuizLeaderboardEntry(user, score, correct, total, connected));
                } catch (NumberFormatException ignored) {
                    // Skip malformed entries safely
                }
            }
        }
        Collections.sort(list);
        return list;
    }

    public static String formatQuizOver(String summary) {
        return MSG_QUIZ_OVER + (summary == null ? "Quiz completed!" : summary.trim().replace('\t', ' '));
    }

    public static String formatSystem(String message) {
        return MSG_SYSTEM + (message == null ? "" : message.trim().replace('\t', ' '));
    }

    public static String formatError(String message) {
        return MSG_ERROR + (message == null ? "Unknown error" : message.trim().replace('\t', ' '));
    }

    /**
     * Reads one protocol line without allowing unbounded buffer memory allocations.
     *
     * @param reader incoming reader
     * @return the line read (without trailing CR/LF), or null if end of stream reached
     * @throws IOException if line exceeds maximum protocol limit or on I/O error
     */
    public static String readLine(Reader reader) throws IOException {
        StringBuilder line = new StringBuilder();
        while (true) {
            int next = reader.read();
            if (next == -1) {
                return line.isEmpty() ? null : line.toString();
            }
            if (next == '\n') {
                return line.toString();
            }
            if (next == '\r') {
                continue;
            }
            if (line.length() >= MAX_PROTOCOL_LINE_LENGTH) {
                throw new IOException("Protocol line exceeds max allowed length of " + MAX_PROTOCOL_LINE_LENGTH);
            }
            line.append((char) next);
        }
    }
}
