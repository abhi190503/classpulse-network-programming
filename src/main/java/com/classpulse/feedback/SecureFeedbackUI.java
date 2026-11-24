package com.classpulse.feedback;

import javax.net.ssl.SSLHandshakeException;
import javax.swing.AbstractAction;
import javax.swing.BorderFactory;
import javax.swing.Box;
import javax.swing.BoxLayout;
import javax.swing.JButton;
import javax.swing.JComponent;
import javax.swing.JFrame;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JProgressBar;
import javax.swing.JScrollPane;
import javax.swing.JTextArea;
import javax.swing.JTextField;
import javax.swing.KeyStroke;
import javax.swing.SwingUtilities;
import javax.swing.SwingWorker;
import javax.swing.UIManager;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;
import javax.swing.plaf.basic.BasicButtonUI;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Font;
import java.awt.GraphicsEnvironment;
import java.awt.GridBagConstraints;
import java.awt.GridBagLayout;
import java.awt.Insets;
import java.awt.event.ActionEvent;
import java.io.IOException;
import java.net.ConnectException;
import java.net.SocketTimeoutException;
import java.nio.CharBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.util.Objects;
import java.util.concurrent.CancellationException;
import java.util.concurrent.ExecutionException;

/** Student feedback panel and independent Swing entry point; networking stays off the EDT. */
public final class SecureFeedbackUI extends JPanel {

    private static final Color BACKGROUND = new Color(245, 247, 251);
    private static final Color INK = new Color(24, 42, 64);
    private static final Color MUTED = new Color(91, 105, 120);
    private static final Color ACCENT = new Color(0, 111, 104);
    private static final Color LINE = new Color(220, 227, 234);
    private static final Color ERROR = new Color(165, 38, 48);
    private static final String OK = "OK: Feedback received securely.";
    private static final String READY = "Ready to send.";

    private final JTextField hostField = new JTextField(SecureFeedbackClient.DEFAULT_HOST, 24);
    private final JTextField portField = new JTextField(Integer.toString(SecureFeedbackClient.DEFAULT_PORT), 6);
    private final JTextArea feedbackArea = new JTextArea(6, 48);
    private final JButton sendButton = new JButton("Send securely");
    private final JButton clearButton = new JButton("Clear");
    private final JLabel byteCount = new JLabel("0 / 4096 UTF-8 bytes");
    private final JLabel statusLabel = new JLabel(READY);
    private final JLabel connectionLabel = new JLabel("Certificate and hostname checks are enabled.");
    private final JProgressBar progressBar = new JProgressBar();
    private final FeedbackSender sender;
    private boolean sending;

    @FunctionalInterface
    interface FeedbackSender {
        SecureFeedbackClient.FeedbackResult send(String host, int port, String feedback) throws Exception;
    }

    /** The default sender uses exactly the same verified TLS client as the console program. */
    public SecureFeedbackUI() {
        this((host, port, feedback) -> SecureFeedbackClient.fromEnvironment(host, port).sendFeedback(feedback));
    }

    SecureFeedbackUI(FeedbackSender sender) {
        if (!SwingUtilities.isEventDispatchThread()) {
            throw new IllegalStateException("Create and access the feedback UI on the Swing event dispatch thread.");
        }
        this.sender = Objects.requireNonNull(sender, "A feedback sender is required.");
        setLayout(new BorderLayout(0, 20));
        setBackground(BACKGROUND);
        setBorder(BorderFactory.createEmptyBorder(24, 28, 24, 28));
        setPreferredSize(new Dimension(760, 650));
        add(buildHeader(), BorderLayout.NORTH);
        add(buildForm(), BorderLayout.CENTER);
        configureActions();
    }

    private JPanel buildHeader() {
        JPanel header = new JPanel();
        header.setOpaque(false);
        header.setLayout(new BoxLayout(header, BoxLayout.Y_AXIS));
        header.add(label("CLASSPULSE", 13, Font.BOLD, ACCENT));
        header.add(Box.createVerticalStrut(8));
        header.add(label("Private feedback", 28, Font.BOLD, INK));
        header.add(Box.createVerticalStrut(6));
        header.add(label("Send a private message to your teacher over verified TLS.", 14, Font.PLAIN, MUTED));
        return header;
    }

    private JPanel buildForm() {
        JPanel form = new JPanel(new BorderLayout(0, 18));
        form.setBackground(Color.WHITE);
        form.setBorder(BorderFactory.createCompoundBorder(BorderFactory.createLineBorder(LINE),
                BorderFactory.createEmptyBorder(22, 22, 20, 22)));
        form.add(buildEndpoint(), BorderLayout.NORTH);

        JPanel message = new JPanel(new BorderLayout(0, 10));
        message.setOpaque(false);
        JLabel feedbackLabel = label("Your feedback", 16, Font.BOLD, INK);
        feedbackLabel.setLabelFor(feedbackArea);
        message.add(feedbackLabel, BorderLayout.NORTH);
        feedbackArea.setName("feedback-area");
        feedbackArea.getAccessibleContext().setAccessibleName("Private feedback");
        feedbackArea.setFont(new Font(Font.SANS_SERIF, Font.PLAIN, 15));
        feedbackArea.setForeground(INK);
        feedbackArea.setLineWrap(true);
        feedbackArea.setWrapStyleWord(true);
        feedbackArea.setMargin(new Insets(10, 10, 10, 10));
        JScrollPane scroll = new JScrollPane(feedbackArea);
        scroll.setBorder(BorderFactory.createLineBorder(LINE));
        message.add(scroll, BorderLayout.CENTER);
        JPanel hint = new JPanel(new BorderLayout(12, 0));
        hint.setOpaque(false);
        hint.add(label("One line. Enter sends; text wraps.", 12, Font.PLAIN, MUTED), BorderLayout.WEST);
        byteCount.setFont(new Font(Font.SANS_SERIF, Font.PLAIN, 12));
        byteCount.setForeground(MUTED);
        hint.add(byteCount, BorderLayout.EAST);
        message.add(hint, BorderLayout.SOUTH);
        form.add(message, BorderLayout.CENTER);

        JPanel footer = new JPanel(new BorderLayout(0, 16));
        footer.setOpaque(false);
        JPanel actions = new JPanel(new FlowLayout(FlowLayout.RIGHT, 10, 0));
        actions.setOpaque(false);
        sendButton.setName("send-feedback");
        sendButton.setFont(new Font(Font.SANS_SERIF, Font.BOLD, 14));
        sendButton.setUI(new BasicButtonUI());
        sendButton.setBackground(ACCENT);
        sendButton.setForeground(Color.WHITE);
        sendButton.setOpaque(true);
        sendButton.setBorder(BorderFactory.createCompoundBorder(BorderFactory.createLineBorder(ACCENT),
                BorderFactory.createEmptyBorder(8, 14, 8, 14)));
        sendButton.setPreferredSize(new Dimension(155, 40));
        clearButton.setFont(new Font(Font.SANS_SERIF, Font.PLAIN, 14));
        clearButton.setPreferredSize(new Dimension(85, 40));
        actions.add(clearButton);
        actions.add(sendButton);
        footer.add(actions, BorderLayout.NORTH);

        JPanel status = new JPanel(new BorderLayout(0, 8));
        status.setBackground(BACKGROUND);
        status.setBorder(BorderFactory.createEmptyBorder(14, 14, 14, 14));
        statusLabel.setName("feedback-status");
        statusLabel.setFont(new Font(Font.SANS_SERIF, Font.BOLD, 13));
        statusLabel.setForeground(INK);
        connectionLabel.setName("connection-status");
        connectionLabel.setFont(new Font(Font.SANS_SERIF, Font.PLAIN, 12));
        connectionLabel.setForeground(MUTED);
        status.add(statusLabel, BorderLayout.NORTH);
        status.add(connectionLabel, BorderLayout.CENTER);
        progressBar.setPreferredSize(new Dimension(100, 4));
        progressBar.setVisible(false);
        status.add(progressBar, BorderLayout.SOUTH);
        footer.add(status, BorderLayout.CENTER);
        form.add(footer, BorderLayout.SOUTH);
        return form;
    }

    private JPanel buildEndpoint() {
        JPanel endpoint = new JPanel(new GridBagLayout());
        endpoint.setOpaque(false);
        GridBagConstraints layout = new GridBagConstraints();
        layout.fill = GridBagConstraints.HORIZONTAL;
        layout.anchor = GridBagConstraints.WEST;
        layout.weightx = 1;
        layout.insets = new Insets(0, 0, 7, 16);
        JLabel hostLabel = label("Server", 13, Font.BOLD, INK);
        hostLabel.setLabelFor(hostField);
        endpoint.add(hostLabel, layout);
        layout.gridx = 1;
        layout.weightx = 0;
        layout.insets = new Insets(0, 0, 7, 0);
        JLabel portLabel = label("Port", 13, Font.BOLD, INK);
        portLabel.setLabelFor(portField);
        endpoint.add(portLabel, layout);
        layout.gridx = 0;
        layout.gridy = 1;
        layout.weightx = 1;
        layout.insets = new Insets(0, 0, 0, 16);
        hostField.setName("server-host");
        portField.setName("server-port");
        for (JTextField field : new JTextField[]{hostField, portField}) {
            field.setFont(new Font(Font.SANS_SERIF, Font.PLAIN, 14));
            field.setMargin(new Insets(7, 8, 7, 8));
        }
        endpoint.add(hostField, layout);
        layout.gridx = 1;
        layout.weightx = 0;
        layout.insets = new Insets(0, 0, 0, 0);
        endpoint.add(portField, layout);
        return endpoint;
    }

    private static JLabel label(String text, int size, int style, Color color) {
        JLabel label = new JLabel(text);
        label.setFont(new Font(Font.SANS_SERIF, style, size));
        label.setForeground(color);
        label.setAlignmentX(LEFT_ALIGNMENT);
        return label;
    }

    private void configureActions() {
        sendButton.addActionListener(event -> sendFeedback());
        clearButton.addActionListener(event -> {
            feedbackArea.setText("");
            statusLabel.setForeground(INK);
            statusLabel.setText(READY);
            connectionLabel.setText("Certificate and hostname checks are enabled.");
            feedbackArea.requestFocusInWindow();
        });
        feedbackArea.getDocument().addDocumentListener(new DocumentListener() {
            @Override public void insertUpdate(DocumentEvent event) { updateByteCount(); }
            @Override public void removeUpdate(DocumentEvent event) { updateByteCount(); }
            @Override public void changedUpdate(DocumentEvent event) { updateByteCount(); }
        });
        feedbackArea.getInputMap(JComponent.WHEN_FOCUSED).put(KeyStroke.getKeyStroke("ENTER"), "send-feedback");
        feedbackArea.getActionMap().put("send-feedback", new AbstractAction() {
            @Override public void actionPerformed(ActionEvent event) { sendFeedback(); }
        });
    }

    private void updateByteCount() {
        try {
            int count = StandardCharsets.UTF_8.newEncoder().encode(CharBuffer.wrap(feedbackArea.getText())).remaining();
            byteCount.setText(count + " / 4096 UTF-8 bytes");
            byteCount.setForeground(count > SecureFeedbackServer.MAX_FEEDBACK_BYTES ? ERROR : MUTED);
        } catch (CharacterCodingException exception) {
            byteCount.setText("Invalid Unicode text");
            byteCount.setForeground(ERROR);
        }
    }

    private void sendFeedback() {
        if (sending) {
            return;
        }
        String host = hostField.getText().strip();
        String feedback = feedbackArea.getText();
        int port;
        try {
            if (host.isBlank() || host.codePoints().anyMatch(value -> Character.isWhitespace(value) || Character.isISOControl(value))) {
                throw new IllegalArgumentException("Enter a valid server hostname or IP address.");
            }
            try {
                port = Integer.parseInt(portField.getText().strip());
            } catch (NumberFormatException exception) {
                throw new IllegalArgumentException("Port must be a number from 1 to 65535.");
            }
            if (port < 1 || port > 65535) {
                throw new IllegalArgumentException("Port must be a number from 1 to 65535.");
            }
            SecureFeedbackClient.validateFeedback(feedback);
        } catch (IllegalArgumentException exception) {
            showError(exception.getMessage());
            return;
        }

        setSending(true);
        statusLabel.setForeground(ACCENT);
        statusLabel.setText("Connecting and sending securely...");
        connectionLabel.setText("Waiting for the server's confirmation.");
        new SwingWorker<SecureFeedbackClient.FeedbackResult, Void>() {
            @Override
            protected SecureFeedbackClient.FeedbackResult doInBackground() throws Exception {
                // Includes truststore loading and cryptographic initialization, not just socket I/O.
                return sender.send(host, port, feedback);
            }

            @Override
            protected void done() {
                try {
                    SecureFeedbackClient.FeedbackResult result = get();
                    if (OK.equals(result.response())) {
                        feedbackArea.setText("");
                        connectionLabel.setText("Verified " + result.protocol() + " / " + result.cipherSuite());
                        statusLabel.setForeground(ACCENT);
                        statusLabel.setText(OK);
                    } else if (result.response().startsWith("ERROR:")) {
                        showError(result.response());
                    } else {
                        showError("Unexpected response. Feedback was not confirmed.");
                    }
                } catch (ExecutionException exception) {
                    showError(messageFor(exception.getCause()));
                } catch (InterruptedException exception) {
                    Thread.currentThread().interrupt();
                    showError("Confirmation was interrupted. Check the server before retrying.");
                } catch (CancellationException exception) {
                    showError("Confirmation was interrupted. Delivery may be unknown; check the server.");
                } finally {
                    setSending(false);
                }
            }
        }.execute();
    }

    private void setSending(boolean value) {
        sending = value;
        sendButton.setEnabled(!value);
        clearButton.setEnabled(!value);
        hostField.setEnabled(!value);
        portField.setEnabled(!value);
        feedbackArea.setEditable(!value);
        sendButton.setText(value ? "Sending..." : "Send securely");
        progressBar.setIndeterminate(value);
        progressBar.setVisible(value);
    }

    private void showError(String message) {
        connectionLabel.setText("No successful confirmation received.");
        statusLabel.setForeground(ERROR);
        if (message.length() > 72) {
            String escaped = message.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;");
            statusLabel.setText("<html><div style='width: 460px;'>" + escaped + "</div></html>");
        } else {
            statusLabel.setText(message);
        }
    }

    private static String messageFor(Throwable failure) {
        if (failure instanceof SSLHandshakeException) {
            return "TLS verification failed. Check the trusted certificate, its dates, and server hostname.";
        }
        if (failure instanceof ConnectException) {
            return "Cannot connect. Start the feedback server and check its hostname and port.";
        }
        if (failure instanceof SocketTimeoutException) {
            return "Request timed out. Delivery may be unknown; check the server before retrying.";
        }
        if (failure instanceof GeneralSecurityException) {
            return "Cannot load the client truststore. Check your TLS setup.";
        }
        if (failure instanceof IllegalArgumentException) {
            return "TLS settings are missing or invalid. Load Use-DevelopmentTls.ps1 in this terminal.";
        }
        if (failure instanceof IOException) {
            return "Feedback was not confirmed. Delivery may be unknown; check the server before retrying.";
        }
        return "Feedback was not confirmed. Check the server before retrying.";
    }

    // Package access lets integration tests exercise the actual controls without a display server.
    JTextField hostField() { return hostField; }
    JTextField portField() { return portField; }
    JTextArea feedbackArea() { return feedbackArea; }
    JButton sendButton() { return sendButton; }
    JButton clearButton() { return clearButton; }
    JLabel statusLabel() { return statusLabel; }
    JLabel connectionLabel() { return connectionLabel; }
    boolean isSending() { return sending; }

    /** Starts the student window; the shared ClassPulse launcher is not required. */
    public static void main(String[] args) {
        if (args.length > 2 || GraphicsEnvironment.isHeadless()) {
            System.err.println("Use a desktop session: SecureFeedbackUI [host [port]].");
            System.exit(1);
            return;
        }
        SwingUtilities.invokeLater(() -> {
            try {
                UIManager.setLookAndFeel(UIManager.getSystemLookAndFeelClassName());
            } catch (Exception exception) {
                // The standard Swing theme remains available if the platform theme cannot load.
            }
            SecureFeedbackUI panel = new SecureFeedbackUI();
            if (args.length >= 1) {
                panel.hostField.setText(args[0]);
            }
            if (args.length == 2) {
                panel.portField.setText(args[1]);
            }
            JFrame frame = new JFrame("ClassPulse - Private Feedback");
            frame.setDefaultCloseOperation(JFrame.DISPOSE_ON_CLOSE);
            frame.setContentPane(panel);
            frame.getRootPane().setDefaultButton(panel.sendButton);
            frame.pack();
            frame.setMinimumSize(new Dimension(700, 600));
            frame.setLocationRelativeTo(null);
            frame.setVisible(true);
            panel.feedbackArea.requestFocusInWindow();
        });
    }
}
