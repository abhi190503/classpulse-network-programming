package com.classpulse.resources;

import com.classpulse.common.ui.ClassPulseTheme;
import javax.swing.SwingUtilities;
import javax.swing.UIManager;

/** Independent entry point for the ClassPulse URL/DNS Learning Resource Hub. */
public final class ResourceHubMain {
    private ResourceHubMain() {
    }

    public static void main(String[] args) {
        SwingUtilities.invokeLater(() -> {
            setSystemLookAndFeel();
            new ResourceHubFrame().setVisible(true);
        });
    }

    private static void setSystemLookAndFeel() {
        try {
            UIManager.setLookAndFeel(UIManager.getSystemLookAndFeelClassName());
        } catch (ReflectiveOperationException | javax.swing.UnsupportedLookAndFeelException exception) {
        }
        ClassPulseTheme.applyGlobalDefaults();
    }
}
