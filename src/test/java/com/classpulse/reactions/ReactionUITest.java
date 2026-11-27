package com.classpulse.reactions;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import javax.swing.SwingUtilities;
import java.awt.GraphicsEnvironment;
import java.lang.reflect.InvocationTargetException;

import static org.junit.jupiter.api.Assertions.*;

class ReactionUITest {

    @Test
    @DisplayName("ReactionUI initializes components with correct default values")
    void testUIInitialization() throws InterruptedException, InvocationTargetException {
        if (GraphicsEnvironment.isHeadless()) {
            // Skip GUI window hierarchy instantiation in headless CI environments
            return;
        }

        ReactionUI[] holder = new ReactionUI[1];
        SwingUtilities.invokeAndWait(() -> {
            holder[0] = new ReactionUI();
        });

        ReactionUI ui = holder[0];
        assertNotNull(ui);
        assertNotNull(ui.getDisplayNameField());
        assertNotNull(ui.getPortSpinner());
        assertNotNull(ui.getStartButton());
        assertNotNull(ui.getStopButton());
        assertNotNull(ui.getStatusIndicator());
        assertNotNull(ui.getReactionFeedArea());

        // Verify initial button states
        assertTrue(ui.getStartButton().isEnabled());
        assertFalse(ui.getStopButton().isEnabled());
        assertEquals("● OFFLINE", ui.getStatusIndicator().getText());

        // Emoji buttons should initially be disabled
        for (var btn : ui.getEmojiButtons()) {
            assertFalse(btn.isEnabled());
        }

        SwingUtilities.invokeAndWait(ui::dispose);
    }
}
