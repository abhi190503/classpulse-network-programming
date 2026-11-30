package com.classpulse.launcher;

import com.classpulse.chat.ChatClientUI;
import com.classpulse.common.ui.ClassPulseTheme;
import com.classpulse.feedback.SecureFeedbackUI;
import com.classpulse.quiz.QuizUI;
import com.classpulse.reactions.ReactionUI;
import com.classpulse.resources.ResourceHubFrame;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Component;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Font;
import java.awt.GridBagConstraints;
import java.awt.GridBagLayout;
import java.awt.Insets;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.function.Supplier;
import javax.swing.BorderFactory;
import javax.swing.Box;
import javax.swing.BoxLayout;
import javax.swing.JButton;
import javax.swing.JFrame;
import javax.swing.JLabel;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.SwingUtilities;

/** Responsive dashboard that connects the five existing module entry points. */
public final class ClassPulseDashboard extends JPanel {
    private static final Color BACKGROUND = ClassPulseTheme.BACKGROUND;
    private static final Color CARD = ClassPulseTheme.CARD;
    private static final Color INK = ClassPulseTheme.TEXT;
    private static final Color MUTED = ClassPulseTheme.SECONDARY_TEXT;
    private static final Color ACCENT = ClassPulseTheme.TEAL;
    private static final Color SUCCESS = ClassPulseTheme.SUCCESS;
    private static final Color ERROR = ClassPulseTheme.ERROR;

    private final ModuleCoordinator coordinator;
    private final EnumMap<ModuleDefinition, JLabel> statuses = new EnumMap<>(ModuleDefinition.class);
    private final EnumMap<ModuleDefinition, List<JButton>> actions = new EnumMap<>(ModuleDefinition.class);

    public ClassPulseDashboard(ModuleCoordinator coordinator) {
        if (!SwingUtilities.isEventDispatchThread()) {
            throw new IllegalStateException("Create the dashboard on the Swing event dispatch thread");
        }
        this.coordinator = coordinator;
        coordinator.setFailureHandler((module, failure) -> SwingUtilities.invokeLater(() -> {
            setStatus(module, "Server stopped unexpectedly", ERROR);
            showFailure(module.title(), failure);
        }));
        setLayout(new BorderLayout());
        setBackground(BACKGROUND);
        add(buildHeader(), BorderLayout.NORTH);
        add(buildModuleList(), BorderLayout.CENTER);
    }

    private JPanel buildHeader() {
        JPanel header = new JPanel();
        header.setBackground(ClassPulseTheme.NAVY);
        header.setBorder(BorderFactory.createEmptyBorder(20, 28, 18, 28));
        header.setLayout(new BoxLayout(header, BoxLayout.Y_AXIS));
        JLabel title = label("ClassPulse", 28, Font.BOLD, Color.WHITE);
        JLabel subtitle = label("Interactive Classroom Networking Platform", 15, Font.PLAIN,
                ClassPulseTheme.HEADER_SECONDARY);
        header.add(title);
        header.add(Box.createVerticalStrut(5));
        header.add(subtitle);
        return header;
    }

    private JScrollPane buildModuleList() {
        JPanel list = new JPanel();
        list.setBackground(BACKGROUND);
        list.setBorder(BorderFactory.createEmptyBorder(18, 22, 20, 22));
        list.setLayout(new BoxLayout(list, BoxLayout.Y_AXIS));

        list.add(createServerCard(ModuleDefinition.CHAT,
                "Server is not running from this launcher.",
                action("Start Chat Server", "chat-start", this::startChatServer),
                action("Open Chat Client", "chat-client", this::openChatClient),
                action("Stop Server", "chat-stop", this::stopChatServer)));
        list.add(Box.createVerticalStrut(12));
        list.add(createCard(ModuleDefinition.REACTIONS,
                "Opens disconnected; choose a local UDP port and connect peers.",
                action("Open Participant Window", "reactions-client", this::openReactions)));
        list.add(Box.createVerticalStrut(12));
        list.add(createServerCard(ModuleDefinition.QUIZ,
                "Server is not running from this launcher.",
                action("Start Quiz Server", "quiz-start", this::startQuizServer),
                action("Open Quiz Client", "quiz-client", this::openQuizClient),
                action("Stop Server", "quiz-stop", this::stopQuizServer)));
        list.add(Box.createVerticalStrut(12));
        list.add(createCard(ModuleDefinition.RESOURCES,
                "Uses outbound URL, DNS, and HTTP networking; no permanent server.",
                action("Open Resource Hub", "resources-client", this::openResources)));
        list.add(Box.createVerticalStrut(12));
        list.add(createServerCard(ModuleDefinition.FEEDBACK,
                "TLS server is not running from this launcher.",
                action("Start TLS Server", "feedback-start", this::startFeedbackServer),
                action("Open Feedback Form", "feedback-client", this::openFeedback),
                action("Stop Server", "feedback-stop", this::stopFeedbackServer)));

        JScrollPane scroll = new JScrollPane(list);
        scroll.setBorder(BorderFactory.createEmptyBorder());
        scroll.getVerticalScrollBar().setUnitIncrement(18);
        return scroll;
    }

    private JPanel createServerCard(ModuleDefinition module, String initialStatus,
                                    JButton start, JButton open, JButton stop) {
        stop.setEnabled(false);
        start.putClientProperty("pairedStop", stop);
        stop.putClientProperty("pairedStart", start);
        return createCard(module, initialStatus, start, open, stop);
    }

    private JPanel createCard(ModuleDefinition module, String initialStatus, JButton... buttons) {
        JPanel card = new JPanel(new GridBagLayout());
        card.setBackground(CARD);
        card.setAlignmentX(Component.LEFT_ALIGNMENT);
        card.setMaximumSize(new Dimension(Integer.MAX_VALUE, 160));
        card.setBorder(ClassPulseTheme.cardBorder());

        GridBagConstraints layout = new GridBagConstraints();
        layout.gridx = 0;
        layout.gridy = 0;
        layout.weightx = 1;
        layout.fill = GridBagConstraints.HORIZONTAL;
        layout.anchor = GridBagConstraints.WEST;
        layout.insets = new Insets(0, 0, 4, 18);
        card.add(label(module.title(), 18, Font.BOLD, INK), layout);

        layout.gridy++;
        card.add(label(module.concept(), 13, Font.PLAIN, MUTED), layout);
        layout.gridy++;
        card.add(label("Network: " + module.endpoint(), 12, Font.BOLD, ACCENT), layout);
        layout.gridy++;
        JLabel status = label(initialStatus, 12, Font.PLAIN, MUTED);
        status.setName(module.name().toLowerCase() + "-status");
        statuses.put(module, status);
        card.add(status, layout);

        JPanel actionPanel = new JPanel(new FlowLayout(FlowLayout.RIGHT, 8, 4));
        actionPanel.setOpaque(false);
        List<JButton> moduleActions = new ArrayList<>();
        for (JButton button : buttons) {
            moduleActions.add(button);
            actionPanel.add(button);
        }
        actions.put(module, List.copyOf(moduleActions));
        layout.gridx = 1;
        layout.gridy = 0;
        layout.gridheight = 4;
        layout.weightx = 0;
        layout.fill = GridBagConstraints.NONE;
        layout.anchor = GridBagConstraints.EAST;
        layout.insets = new Insets(0, 8, 0, 0);
        card.add(actionPanel, layout);
        return card;
    }

    private JButton action(String text, String name, Runnable task) {
        JButton button = new JButton(text);
        button.setName(name);
        if (name.endsWith("-stop")) {
            ClassPulseTheme.styleDangerButton(button);
        } else if (name.endsWith("-start")) {
            ClassPulseTheme.stylePrimaryButton(button);
        } else {
            ClassPulseTheme.styleSecondaryButton(button);
        }
        button.addActionListener(event -> task.run());
        return button;
    }

    private void startChatServer() {
        runServerStart(ModuleDefinition.CHAT, coordinator::startChatServer,
                "Chat server running on TCP port ");
    }

    private void stopChatServer() {
        runServerStop(ModuleDefinition.CHAT, coordinator.stopChatServer(),
                "Chat server stopped.");
    }

    private void startQuizServer() {
        runServerStart(ModuleDefinition.QUIZ, coordinator::startQuizServer,
                "Quiz server running on TCP port ");
    }

    private void stopQuizServer() {
        runServerStop(ModuleDefinition.QUIZ, coordinator.stopQuizServer(),
                "Quiz server stopped.");
    }

    private void startFeedbackServer() {
        runServerStart(ModuleDefinition.FEEDBACK, coordinator::startFeedbackServer,
                "Verified TLS server running on port ");
    }

    private void stopFeedbackServer() {
        runServerStop(ModuleDefinition.FEEDBACK, coordinator.stopFeedbackServer(),
                "TLS server stopped.");
    }

    private void runServerStart(ModuleDefinition module,
                                Supplier<CompletableFuture<Integer>> operation, String successPrefix) {
        JButton start = actions.get(module).get(0);
        JButton stop = (JButton) start.getClientProperty("pairedStop");
        start.setEnabled(false);
        setStatus(module, "Starting server...", MUTED);
        CompletableFuture<Integer> future;
        try {
            future = operation.get();
        } catch (RuntimeException failure) {
            serverActionFailed(module, start, stop, failure);
            return;
        }
        future.whenComplete((port, failure) -> SwingUtilities.invokeLater(() -> {
            if (failure == null) {
                stop.setEnabled(true);
                setStatus(module, successPrefix + port + ".", SUCCESS);
            } else {
                serverActionFailed(module, start, stop, failure);
            }
        }));
    }

    private void runServerStop(ModuleDefinition module, CompletableFuture<Void> operation,
                               String successMessage) {
        JButton start = actions.get(module).get(0);
        JButton stop = (JButton) start.getClientProperty("pairedStop");
        stop.setEnabled(false);
        setStatus(module, "Stopping server...", MUTED);
        operation.whenComplete((ignored, failure) -> SwingUtilities.invokeLater(() -> {
            start.setEnabled(true);
            if (failure == null) {
                setStatus(module, successMessage, MUTED);
            } else {
                showFailure(module.title(), failure);
                setStatus(module, "Server shutdown reported an error.", ERROR);
            }
        }));
    }

    private void serverActionFailed(ModuleDefinition module, JButton start, JButton stop,
                                    Throwable failure) {
        start.setEnabled(true);
        stop.setEnabled(false);
        setStatus(module, "Server did not start.", ERROR);
        showFailure(module.title(), failure);
    }

    private void openChatClient() {
        openWindow(ModuleDefinition.CHAT, () -> new ChatClientUI().setVisible(true));
    }

    private void openReactions() {
        openWindow(ModuleDefinition.REACTIONS, () -> {
            ReactionUI frame = new ReactionUI();
            frame.setDefaultCloseOperation(JFrame.DISPOSE_ON_CLOSE);
            frame.setVisible(true);
        });
    }

    private void openQuizClient() {
        openWindow(ModuleDefinition.QUIZ, () -> {
            QuizUI panel = new QuizUI();
            JFrame frame = new JFrame("ClassPulse - Multithreaded Live Quiz");
            frame.setDefaultCloseOperation(JFrame.DISPOSE_ON_CLOSE);
            frame.setContentPane(panel);
            frame.pack();
            frame.setMinimumSize(new Dimension(800, 560));
            frame.setLocationByPlatform(true);
            frame.addWindowListener(new WindowAdapter() {
                @Override
                public void windowClosing(WindowEvent event) {
                    panel.disconnectFromServer();
                }
            });
            frame.setVisible(true);
        });
    }

    private void openResources() {
        openWindow(ModuleDefinition.RESOURCES, () -> {
            ResourceHubFrame frame = new ResourceHubFrame();
            frame.setDefaultCloseOperation(JFrame.DISPOSE_ON_CLOSE);
            frame.setVisible(true);
        });
    }

    private void openFeedback() {
        openWindow(ModuleDefinition.FEEDBACK, () -> {
            SecureFeedbackUI panel = new SecureFeedbackUI();
            JFrame frame = new JFrame("ClassPulse - Private Feedback");
            frame.setDefaultCloseOperation(JFrame.DISPOSE_ON_CLOSE);
            frame.setContentPane(panel);
            frame.getRootPane().setDefaultButton(findButton(panel, "send-feedback"));
            frame.pack();
            frame.setMinimumSize(new Dimension(700, 600));
            frame.setLocationByPlatform(true);
            frame.setVisible(true);
        });
    }

    private static JButton findButton(Component component, String name) {
        if (component instanceof JButton button && name.equals(button.getName())) {
            return button;
        }
        if (component instanceof java.awt.Container container) {
            for (Component child : container.getComponents()) {
                JButton match = findButton(child, name);
                if (match != null) {
                    return match;
                }
            }
        }
        return null;
    }

    private void openWindow(ModuleDefinition module, Runnable opener) {
        try {
            opener.run();
        } catch (RuntimeException failure) {
            showFailure(module.title(), failure);
        }
    }

    private void setStatus(ModuleDefinition module, String text, Color color) {
        JLabel label = statuses.get(module);
        label.setText(text);
        label.setForeground(color);
    }

    private void showFailure(String moduleName, Throwable failure) {
        Throwable cause = unwrap(failure);
        String detail = cause.getMessage();
        if (detail == null || detail.isBlank()) {
            detail = cause.getClass().getSimpleName();
        }
        JOptionPane.showMessageDialog(this, detail, moduleName + " - Unable to continue",
                JOptionPane.ERROR_MESSAGE);
    }

    private static Throwable unwrap(Throwable failure) {
        Throwable result = failure;
        while ((result instanceof CompletionException || result instanceof java.util.concurrent.ExecutionException)
                && result.getCause() != null) {
            result = result.getCause();
        }
        return result;
    }

    private static JLabel label(String text, int size, int style, Color color) {
        JLabel label = new JLabel(text);
        label.setFont(ClassPulseTheme.font(style, size));
        label.setForeground(color);
        return label;
    }

    void prepareForShutdown() {
        for (List<JButton> buttons : actions.values()) {
            buttons.forEach(button -> button.setEnabled(false));
        }
        statuses.forEach((module, status) -> {
            status.setText("Closing...");
            status.setForeground(MUTED);
        });
    }

    int getActionCount(ModuleDefinition module) {
        return actions.get(module).size();
    }
}
