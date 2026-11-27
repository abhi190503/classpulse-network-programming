package com.classpulse.quiz;

import javax.swing.BorderFactory;
import javax.swing.ButtonGroup;
import javax.swing.DefaultListModel;
import javax.swing.JButton;
import javax.swing.JFrame;
import javax.swing.JLabel;
import javax.swing.JList;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JRadioButton;
import javax.swing.JScrollPane;
import javax.swing.JTextArea;
import javax.swing.JTextField;
import javax.swing.SwingUtilities;
import javax.swing.UIManager;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Font;
import java.awt.GraphicsEnvironment;
import java.awt.GridLayout;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

/**
 * Java Swing GUI client for the ClassPulse Multithreaded Quiz.
 *
 * <p>Strictly offloads all socket networking from the Event Dispatch Thread (EDT)
 * and safely updates UI components on the EDT via {@link SwingUtilities#invokeLater}.</p>
 */
public final class QuizUI extends JPanel implements QuizEventListener {

    private static final Color BG_COLOR = new Color(245, 247, 251);
    private static final Color HEADER_COLOR = new Color(24, 42, 64);
    private static final Color ACCENT_COLOR = new Color(0, 111, 104);
    private static final Color CARD_BG = Color.WHITE;
    private static final Color CORRECT_COLOR = new Color(34, 139, 34);
    private static final Color INCORRECT_COLOR = new Color(178, 34, 34);
    private static final Color OPTION_NORMAL_COLOR = new Color(30, 41, 59);
    private static final Color OPTION_SELECTED_COLOR = new Color(0, 85, 185);

    private final JTextField hostField = new JTextField(QuizClient.DEFAULT_HOST, 10);
    private final JTextField portField = new JTextField(String.valueOf(QuizClient.DEFAULT_PORT), 5);
    private final JTextField usernameField = new JTextField("Student" + (int) (Math.random() * 900 + 100), 10);
    private final JButton connectButton = new JButton("Join Quiz");
    private final JButton disconnectButton = new JButton("Leave");

    // Question area
    private final JLabel progressLabel = new JLabel("Join a quiz session to begin");
    private final JTextArea questionTextArea = new JTextArea(3, 30);
    private final ButtonGroup optionsGroup = new ButtonGroup();
    private final List<JRadioButton> optionRadioButtons = new ArrayList<>();
    private final JPanel optionsPanel = new JPanel(new GridLayout(0, 1, 5, 5));
    private final JButton submitButton = new JButton("Submit Answer");
    private final JLabel feedbackLabel = new JLabel(" ");

    // Leaderboard area
    private final DefaultListModel<String> leaderboardModel = new DefaultListModel<>();
    private final JList<String> leaderboardList = new JList<>(leaderboardModel);
    private final JTextArea systemLogArea = new JTextArea(5, 25);

    // Status bar
    private final JLabel statusLabel = new JLabel("Status: Disconnected");
    private final JLabel scoreLabel = new JLabel("Score: 0 pts");

    private volatile QuizClient client;
    private volatile QuizQuestion currentQuestion;
    private volatile int currentTotalQuestions = 0;

    public QuizUI() {
        setLayout(new BorderLayout(10, 10));
        setBackground(BG_COLOR);
        setBorder(BorderFactory.createEmptyBorder(12, 12, 12, 12));

        add(createTopPanel(), BorderLayout.NORTH);
        add(createCenterPanel(), BorderLayout.CENTER);
        add(createBottomPanel(), BorderLayout.SOUTH);

        setupActions();
        resetQuestionCard();
    }

    private JPanel createTopPanel() {
        JPanel panel = new JPanel(new FlowLayout(FlowLayout.LEFT, 10, 5));
        panel.setBackground(CARD_BG);
        panel.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createLineBorder(new Color(220, 227, 234)),
                BorderFactory.createEmptyBorder(6, 10, 6, 10)
        ));

        panel.add(new JLabel("Host:"));
        panel.add(hostField);
        panel.add(new JLabel("Port:"));
        panel.add(portField);
        panel.add(new JLabel("Name:"));
        panel.add(usernameField);

        connectButton.setBackground(ACCENT_COLOR);
        connectButton.setForeground(Color.WHITE);
        connectButton.setFocusPainted(false);
        panel.add(connectButton);

        disconnectButton.setEnabled(false);
        disconnectButton.setBackground(new Color(230, 235, 240));
        disconnectButton.setForeground(new Color(130, 140, 150));
        disconnectButton.setFocusPainted(false);
        panel.add(disconnectButton);

        return panel;
    }

    private JPanel createCenterPanel() {
        JPanel center = new JPanel(new GridLayout(1, 2, 12, 0));
        center.setOpaque(false);

        // Left: Question Card
        JPanel questionCard = new JPanel(new BorderLayout(8, 8));
        questionCard.setBackground(CARD_BG);
        questionCard.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createLineBorder(new Color(220, 227, 234)),
                BorderFactory.createEmptyBorder(12, 12, 12, 12)
        ));

        progressLabel.setFont(new Font("Segoe UI", Font.BOLD, 14));
        progressLabel.setForeground(HEADER_COLOR);
        questionCard.add(progressLabel, BorderLayout.NORTH);

        JPanel qContent = new JPanel(new BorderLayout(6, 6));
        qContent.setOpaque(false);

        questionTextArea.setWrapStyleWord(true);
        questionTextArea.setLineWrap(true);
        questionTextArea.setEditable(false);
        questionTextArea.setFont(new Font("Segoe UI", Font.PLAIN, 13));
        questionTextArea.setBackground(new Color(250, 252, 255));
        questionTextArea.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createLineBorder(new Color(210, 220, 230)),
                BorderFactory.createEmptyBorder(8, 8, 8, 8)
        ));
        qContent.add(new JScrollPane(questionTextArea), BorderLayout.NORTH);

        optionsPanel.setOpaque(false);
        qContent.add(optionsPanel, BorderLayout.CENTER);

        JPanel submitPanel = new JPanel(new BorderLayout(6, 6));
        submitPanel.setOpaque(false);

        submitButton.setFocusPainted(false);
        updateSubmitButtonState(false);

        feedbackLabel.setFont(new Font("Segoe UI", Font.BOLD, 12));
        feedbackLabel.setHorizontalAlignment(JLabel.CENTER);

        submitPanel.add(submitButton, BorderLayout.NORTH);
        submitPanel.add(feedbackLabel, BorderLayout.SOUTH);

        qContent.add(submitPanel, BorderLayout.SOUTH);
        questionCard.add(qContent, BorderLayout.CENTER);

        // Right: Leaderboard & System Messages
        JPanel rightPanel = new JPanel(new BorderLayout(8, 8));
        rightPanel.setBackground(CARD_BG);
        rightPanel.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createLineBorder(new Color(220, 227, 234)),
                BorderFactory.createEmptyBorder(12, 12, 12, 12)
        ));

        JLabel lbTitle = new JLabel("Live Leaderboard (Thread-Safe Rankings)");
        lbTitle.setFont(new Font("Segoe UI", Font.BOLD, 13));
        lbTitle.setForeground(HEADER_COLOR);
        rightPanel.add(lbTitle, BorderLayout.NORTH);

        leaderboardList.setFont(new Font("Monospaced", Font.PLAIN, 12));
        leaderboardList.setBackground(new Color(250, 252, 255));
        JScrollPane lbScroll = new JScrollPane(leaderboardList);
        lbScroll.setPreferredSize(new Dimension(280, 160));
        rightPanel.add(lbScroll, BorderLayout.CENTER);

        JPanel logPanel = new JPanel(new BorderLayout(4, 4));
        logPanel.setOpaque(false);
        JLabel logTitle = new JLabel("Announcements & Activity:");
        logTitle.setFont(new Font("Segoe UI", Font.PLAIN, 11));
        logPanel.add(logTitle, BorderLayout.NORTH);

        systemLogArea.setEditable(false);
        systemLogArea.setFont(new Font("Segoe UI", Font.PLAIN, 11));
        systemLogArea.setLineWrap(true);
        systemLogArea.setWrapStyleWord(true);
        logPanel.add(new JScrollPane(systemLogArea), BorderLayout.CENTER);

        rightPanel.add(logPanel, BorderLayout.SOUTH);

        center.add(questionCard);
        center.add(rightPanel);
        return center;
    }

    private JPanel createBottomPanel() {
        JPanel statusPanel = new JPanel(new BorderLayout(10, 0));
        statusPanel.setBackground(CARD_BG);
        statusPanel.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createLineBorder(new Color(220, 227, 234)),
                BorderFactory.createEmptyBorder(6, 12, 6, 12)
        ));

        statusLabel.setFont(new Font("Segoe UI", Font.PLAIN, 12));
        scoreLabel.setFont(new Font("Segoe UI", Font.BOLD, 13));
        scoreLabel.setForeground(ACCENT_COLOR);

        statusPanel.add(statusLabel, BorderLayout.WEST);
        statusPanel.add(scoreLabel, BorderLayout.EAST);
        return statusPanel;
    }

    private void setupActions() {
        connectButton.addActionListener(e -> connectToServer());
        disconnectButton.addActionListener(e -> disconnectFromServer());
        submitButton.addActionListener(e -> submitSelectedAnswer());
    }

    private void connectToServer() {
        String host = hostField.getText().trim();
        String portStr = portField.getText().trim();
        String username = usernameField.getText().trim();

        if (host.isEmpty() || portStr.isEmpty() || username.isEmpty()) {
            JOptionPane.showMessageDialog(this, "Please enter Host, Port, and Player Name", "Input Required", JOptionPane.WARNING_MESSAGE);
            return;
        }

        int port;
        try {
            port = Integer.parseInt(portStr);
            if (port < 1 || port > 65535) throw new NumberFormatException();
        } catch (NumberFormatException ex) {
            JOptionPane.showMessageDialog(this, "Port must be an integer between 1 and 65535", "Invalid Port", JOptionPane.ERROR_MESSAGE);
            return;
        }

        connectButton.setEnabled(false);
        statusLabel.setText("Status: Connecting to " + host + ":" + port + "...");

        // Offload network connection from EDT
        new Thread(() -> {
            try {
                QuizClient newClient = new QuizClient(host, port, username, this);
                this.client = newClient;
                newClient.connect();
            } catch (Exception ex) {
                SwingUtilities.invokeLater(() -> {
                    connectButton.setEnabled(true);
                    connectButton.setBackground(ACCENT_COLOR);
                    connectButton.setForeground(Color.WHITE);
                    statusLabel.setText("Status: Connection failed (" + ex.getMessage() + ")");
                    JOptionPane.showMessageDialog(QuizUI.this, "Connection failed: " + ex.getMessage(), "Connection Error", JOptionPane.ERROR_MESSAGE);
                });
            }
        }, "quiz-ui-connector").start();
    }

    /** Disconnects this client without blocking the Swing event dispatch thread. */
    public void disconnectFromServer() {
        disconnectButton.setEnabled(false);
        // Offload network quit from EDT
        new Thread(() -> {
            QuizClient c = this.client;
            if (c != null) {
                c.sendQuit();
            }
        }, "quiz-ui-disconnect").start();
    }

    private void submitSelectedAnswer() {
        QuizQuestion q = this.currentQuestion;
        if (q == null) return;

        int selectedIndex = -1;
        for (int i = 0; i < optionRadioButtons.size(); i++) {
            if (optionRadioButtons.get(i).isSelected()) {
                selectedIndex = i;
                break;
            }
        }

        if (selectedIndex == -1) {
            JOptionPane.showMessageDialog(this, "Please select an option before submitting.", "Select Option", JOptionPane.INFORMATION_MESSAGE);
            return;
        }

        final int chosenOpt = selectedIndex;
        updateSubmitButtonState(false);
        for (JRadioButton rb : optionRadioButtons) {
            rb.setEnabled(false);
            if (rb.isSelected()) {
                rb.setFont(new Font("Segoe UI", Font.BOLD, 13));
                rb.setForeground(OPTION_SELECTED_COLOR);
            } else {
                rb.setForeground(new Color(120, 130, 140));
            }
        }
        feedbackLabel.setText("Submitting answer...");
        feedbackLabel.setForeground(HEADER_COLOR);

        // Offload network write from EDT
        new Thread(() -> {
            try {
                QuizClient c = this.client;
                if (c != null) {
                    c.sendAnswer(q.getId(), chosenOpt);
                }
            } catch (IOException ex) {
                SwingUtilities.invokeLater(() -> {
                    feedbackLabel.setText("Failed to send answer: " + ex.getMessage());
                    feedbackLabel.setForeground(INCORRECT_COLOR);
                });
            }
        }, "quiz-ui-submitter").start();
    }

    private void resetQuestionCard() {
        progressLabel.setText("Waiting for session to begin...");
        questionTextArea.setText("When you connect, quiz questions will appear here.");
        optionsGroup.clearSelection();
        optionsPanel.removeAll();
        optionRadioButtons.clear();
        updateSubmitButtonState(false);
        feedbackLabel.setText(" ");
        optionsPanel.revalidate();
        optionsPanel.repaint();
    }

    private void updateSubmitButtonState(boolean enabled) {
        submitButton.setEnabled(enabled);
        if (enabled) {
            submitButton.setBackground(ACCENT_COLOR);
            submitButton.setForeground(Color.WHITE);
        } else {
            submitButton.setBackground(new Color(230, 235, 240));
            submitButton.setForeground(new Color(130, 140, 150));
        }
    }

    private void updateRadioSelectionColors() {
        for (JRadioButton rb : optionRadioButtons) {
            if (rb.isSelected()) {
                rb.setFont(new Font("Segoe UI", Font.BOLD, 13));
                rb.setForeground(OPTION_SELECTED_COLOR);
            } else {
                rb.setFont(new Font("Segoe UI", Font.PLAIN, 12));
                rb.setForeground(OPTION_NORMAL_COLOR);
            }
        }
    }

    // ==========================================
    // QuizEventListener Callbacks (dispatched to EDT)
    // ==========================================

    @Override
    public void onConnected(String host, int port) {
        SwingUtilities.invokeLater(() -> {
            connectButton.setEnabled(false);
            connectButton.setBackground(new Color(230, 235, 240));
            connectButton.setForeground(new Color(130, 140, 150));

            disconnectButton.setEnabled(true);
            disconnectButton.setBackground(new Color(178, 34, 34));
            disconnectButton.setForeground(Color.WHITE);

            hostField.setEditable(false);
            portField.setEditable(false);
            usernameField.setEditable(false);
            statusLabel.setText("Status: Connected to " + host + ":" + port);
        });
    }

    @Override
    public void onWelcome(String username, int totalQuestions) {
        SwingUtilities.invokeLater(() -> {
            this.currentTotalQuestions = totalQuestions;
            statusLabel.setText("Status: Welcome " + username + "! (" + totalQuestions + " questions total)");
            systemLogArea.append("Joined quiz session. Total questions: " + totalQuestions + "\n");
        });
    }

    @Override
    public void onQuestion(QuizQuestion question, int totalQuestions) {
        SwingUtilities.invokeLater(() -> {
            this.currentQuestion = question;
            this.currentTotalQuestions = totalQuestions;

            progressLabel.setText("Question #" + question.getId() + " of " + totalQuestions);
            questionTextArea.setText(question.getQuestionText());

            optionsGroup.clearSelection();
            optionsPanel.removeAll();
            optionRadioButtons.clear();

            for (String optText : question.getOptions()) {
                JRadioButton rb = new JRadioButton(optText);
                rb.setOpaque(false);
                rb.setFont(new Font("Segoe UI", Font.PLAIN, 12));
                rb.setForeground(OPTION_NORMAL_COLOR);
                optionsGroup.add(rb);
                optionRadioButtons.add(rb);
                optionsPanel.add(rb);

                rb.addActionListener(e -> {
                    updateSubmitButtonState(true);
                    updateRadioSelectionColors();
                });
            }

            updateSubmitButtonState(false);
            feedbackLabel.setText("Select an option and click Submit Answer.");
            feedbackLabel.setForeground(HEADER_COLOR);

            optionsPanel.revalidate();
            optionsPanel.repaint();
        });
    }

    @Override
    public void onResult(int questionId, boolean correct, int correctOptionIndex, int earnedPoints, int totalScore) {
        SwingUtilities.invokeLater(() -> {
            scoreLabel.setText("Score: " + totalScore + " pts");
            if (correct) {
                feedbackLabel.setText("✓ Correct! +" + earnedPoints + " points (Total: " + totalScore + " pts)");
                feedbackLabel.setForeground(CORRECT_COLOR);
            } else {
                feedbackLabel.setText("✗ Incorrect! Correct option was #" + (correctOptionIndex + 1));
                feedbackLabel.setForeground(INCORRECT_COLOR);
            }
        });
    }

    @Override
    public void onLeaderboard(List<QuizLeaderboardEntry> leaderboard) {
        SwingUtilities.invokeLater(() -> {
            leaderboardModel.clear();
            int rank = 1;
            for (QuizLeaderboardEntry entry : leaderboard) {
                String line = String.format("%2d. %-14s : %3d pts (%d/%d)",
                        rank++, entry.getUsername(), entry.getScore(), entry.getCorrectAnswers(), entry.getTotalAnswered());
                leaderboardModel.addElement(line);
            }
        });
    }

    @Override
    public void onQuizOver(String summary) {
        SwingUtilities.invokeLater(() -> {
            progressLabel.setText("Quiz Completed!");
            questionTextArea.setText(summary);
            optionsPanel.removeAll();
            optionRadioButtons.clear();
            submitButton.setEnabled(false);
            feedbackLabel.setText("Quiz finished! Check your final ranking on the leaderboard.");
            feedbackLabel.setForeground(ACCENT_COLOR);
            systemLogArea.append("QUIZ COMPLETED: " + summary + "\n");
        });
    }

    @Override
    public void onSystemMessage(String message) {
        SwingUtilities.invokeLater(() -> {
            systemLogArea.append("[SYSTEM] " + message + "\n");
            systemLogArea.setCaretPosition(systemLogArea.getDocument().getLength());
        });
    }

    @Override
    public void onError(String errorMessage) {
        SwingUtilities.invokeLater(() -> {
            feedbackLabel.setText("Notice: " + errorMessage);
            feedbackLabel.setForeground(INCORRECT_COLOR);
            systemLogArea.append("[ERROR] " + errorMessage + "\n");
        });
    }

    @Override
    public void onDisconnected(String reason) {
        SwingUtilities.invokeLater(() -> {
            connectButton.setEnabled(true);
            connectButton.setBackground(ACCENT_COLOR);
            connectButton.setForeground(Color.WHITE);

            disconnectButton.setEnabled(false);
            disconnectButton.setBackground(new Color(230, 235, 240));
            disconnectButton.setForeground(new Color(130, 140, 150));

            hostField.setEditable(true);
            portField.setEditable(true);
            usernameField.setEditable(true);
            statusLabel.setText("Status: Disconnected (" + reason + ")");
            resetQuestionCard();
            systemLogArea.append("Disconnected: " + reason + "\n");
        });
    }

    /**
     * Standalone GUI launcher for student quiz participation.
     */
    public static void main(String[] args) {
        if (GraphicsEnvironment.isHeadless()) {
            System.err.println("QuizUI requires a desktop environment with display capabilities.");
            System.exit(1);
            return;
        }

        SwingUtilities.invokeLater(() -> {
            try {
                UIManager.setLookAndFeel(UIManager.getSystemLookAndFeelClassName());
            } catch (Exception ignored) {
            }

            JFrame frame = new JFrame("ClassPulse - Multithreaded Live Quiz");
            frame.setDefaultCloseOperation(JFrame.EXIT_ON_CLOSE);

            QuizUI ui = new QuizUI();
            if (args.length > 0) {
                ui.hostField.setText(args[0]);
            }
            if (args.length > 1) {
                ui.portField.setText(args[1]);
            }
            if (args.length > 2) {
                ui.usernameField.setText(args[2]);
            }

            frame.setContentPane(ui);
            frame.pack();
            frame.setMinimumSize(new Dimension(800, 560));
            frame.setLocationRelativeTo(null);
            frame.setVisible(true);
        });
    }
}
