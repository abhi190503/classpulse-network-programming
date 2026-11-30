package com.classpulse.launcher;

import com.classpulse.common.ui.ClassPulseTheme;
import java.awt.Dimension;
import java.awt.GraphicsEnvironment;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;
import javax.swing.JFrame;
import javax.swing.SwingUtilities;
import javax.swing.UIManager;

/** Canonical entry point for the unified ClassPulse desktop application. */
public final class ClassPulseApp {

    private static final String APPLICATION_NAME = "ClassPulse - Interactive Classroom Application";

    private ClassPulseApp() {
    }

    public static String getApplicationName() {
        return APPLICATION_NAME;
    }

    public static void main(String[] args) {
        if (GraphicsEnvironment.isHeadless()) {
            System.out.println(APPLICATION_NAME + " requires a desktop environment.");
            return;
        }
        SwingUtilities.invokeLater(ClassPulseApp::showDashboard);
    }

    private static void showDashboard() {
        setSystemLookAndFeel();
        ModuleCoordinator coordinator = new ModuleCoordinator();
        ClassPulseDashboard dashboard = new ClassPulseDashboard(coordinator);
        JFrame frame = new JFrame(APPLICATION_NAME);
        frame.setDefaultCloseOperation(JFrame.DO_NOTHING_ON_CLOSE);
        frame.setContentPane(dashboard);
        frame.setMinimumSize(new Dimension(820, 620));
        frame.setSize(new Dimension(1040, 760));
        frame.setLocationRelativeTo(null);
        frame.addWindowListener(new WindowAdapter() {
            @Override
            public void windowClosing(WindowEvent event) {
                dashboard.prepareForShutdown();
                coordinator.closeAsync().whenComplete((ignored, failure) ->
                        SwingUtilities.invokeLater(frame::dispose));
            }
        });
        frame.setVisible(true);
    }

    private static void setSystemLookAndFeel() {
        try {
            UIManager.setLookAndFeel(UIManager.getSystemLookAndFeelClassName());
        } catch (Exception ignored) {
            // Swing's cross-platform look and feel remains a reliable fallback.
        }
        ClassPulseTheme.applyGlobalDefaults();
    }
}
