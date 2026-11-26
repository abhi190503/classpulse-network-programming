package com.classpulse.quiz;

import java.util.List;

/**
 * Callback listener interface for incoming quiz events from the server.
 */
public interface QuizEventListener {

    /** Invoked when successfully connected to the quiz server socket. */
    void onConnected(String host, int port);

    /** Invoked when the server accepts our JOIN command. */
    void onWelcome(String username, int totalQuestions);

    /** Invoked when a new quiz question arrives. */
    void onQuestion(QuizQuestion question, int totalQuestions);

    /** Invoked when the server grades our submitted answer. */
    void onResult(int questionId, boolean correct, int correctOptionIndex, int earnedPoints, int totalScore);

    /** Invoked when an updated leaderboard snapshot is broadcast. */
    void onLeaderboard(List<QuizLeaderboardEntry> leaderboard);

    /** Invoked when all quiz questions have been completed. */
    void onQuizOver(String summary);

    /** Invoked for informational announcements from the server. */
    void onSystemMessage(String message);

    /** Invoked when the server sends an error notice. */
    void onError(String errorMessage);

    /** Invoked when the client socket disconnects or closes. */
    void onDisconnected(String reason);
}
