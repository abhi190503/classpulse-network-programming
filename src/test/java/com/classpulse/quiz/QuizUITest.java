package com.classpulse.quiz;

import org.junit.jupiter.api.Test;

import javax.swing.SwingUtilities;
import javax.swing.JButton;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.*;

class QuizUITest {

    @Test
    void testQuizUIComponentsInstantiation() throws Exception {
        AtomicReference<QuizUI> uiRef = new AtomicReference<>();
        SwingUtilities.invokeAndWait(() -> {
            QuizUI ui = new QuizUI();
            uiRef.set(ui);
        });

        QuizUI ui = uiRef.get();
        assertNotNull(ui);

        assertReadable(ui.getConnectButton(), "Join Quiz", true);
        assertReadable(ui.getDisconnectButton(), "Leave", false);
        assertReadable(ui.getSubmitButton(), "Submit Answer", false);

        ui.onConnected("localhost", 5003);
        flushEdt();
        assertFalse(ui.getConnectButton().isEnabled());
        assertReadable(ui.getConnectButton(), "Join Quiz", false);
        assertReadable(ui.getDisconnectButton(), "Leave", true);

        ui.onWelcome("Student1", 5);
        ui.onQuestion(new QuizQuestion(1, "Test Q?", List.of("A", "B"), 0, ""), 5);
        flushEdt();
        assertFalse(ui.getSubmitButton().isEnabled());
        SwingUtilities.invokeAndWait(() -> ui.getOptionRadioButtons().get(0).doClick());
        assertReadable(ui.getSubmitButton(), "Submit Answer", true);

        ui.onResult(1, true, 0, 10, 10);
        ui.onLeaderboard(List.of(
                new QuizLeaderboardEntry("Student1", 10, 1, 1, true),
                new QuizLeaderboardEntry("Student2", 0, 0, 0, false)));
        flushEdt();
        assertTrue(ui.getLeaderboardModel().get(1).contains("[left]"));

        ui.onQuizOver("Summary test");
        flushEdt();
        assertReadable(ui.getSubmitButton(), "Submit Answer", false);

        ui.onDisconnected("Done");
        flushEdt();
        assertReadable(ui.getConnectButton(), "Join Quiz", true);
        assertReadable(ui.getDisconnectButton(), "Leave", false);
        assertReadable(ui.getSubmitButton(), "Submit Answer", false);
    }

    private static void assertReadable(JButton button, String label, boolean enabled) {
        assertEquals(label, button.getText());
        assertEquals(enabled, button.isEnabled());
        assertNotEquals(button.getBackground(), button.getForeground(),
                label + " must retain contrasting text in every state");
    }

    private static void flushEdt() throws Exception {
        SwingUtilities.invokeAndWait(() -> { });
    }
}
