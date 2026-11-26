package com.classpulse.quiz;

import org.junit.jupiter.api.Test;

import javax.swing.SwingUtilities;
import java.awt.GraphicsEnvironment;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.*;

class QuizUITest {

    @Test
    void testQuizUIComponentsInstantiation() throws Exception {
        if (GraphicsEnvironment.isHeadless()) {
            // Skip GUI component hierarchy tests in headless CI environments
            return;
        }

        AtomicReference<QuizUI> uiRef = new AtomicReference<>();
        SwingUtilities.invokeAndWait(() -> {
            QuizUI ui = new QuizUI();
            uiRef.set(ui);
        });

        QuizUI ui = uiRef.get();
        assertNotNull(ui);

        // Test event callbacks safely on EDT
        SwingUtilities.invokeAndWait(() -> {
            ui.onConnected("localhost", 5003);
            ui.onWelcome("Student1", 5);
            ui.onQuestion(new QuizQuestion(1, "Test Q?", List.of("A", "B"), 0, ""), 5);
            ui.onResult(1, true, 0, 10, 10);
            ui.onLeaderboard(List.of(new QuizLeaderboardEntry("Student1", 10, 1, 1)));
            ui.onSystemMessage("System msg test");
            ui.onError("Error test");
            ui.onQuizOver("Summary test");
            ui.onDisconnected("Done");
        });
    }
}
