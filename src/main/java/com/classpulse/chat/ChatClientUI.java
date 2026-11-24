package com.classpulse.chat;

import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.FlowLayout;
import java.awt.GridBagConstraints;
import java.awt.GridBagLayout;
import java.awt.Insets;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;
import java.io.IOException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import javax.swing.BorderFactory;
import javax.swing.JButton;
import javax.swing.JFrame;
import javax.swing.JLabel;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JTextArea;
import javax.swing.JTextField;
import javax.swing.SwingUtilities;
import javax.swing.SwingWorker;

/** Simple responsive Swing interface for a ClassPulse TCP chat client. */
public final class ChatClientUI extends JFrame implements ChatClient.Listener {
    private final JTextField hostField = new JTextField("localhost", 12);
    private final JTextField portField = new JTextField(String.valueOf(ChatServer.DEFAULT_PORT), 5);
    private final JTextField usernameField = new JTextField(12);
    private final JButton connectButton = new JButton("Connect");
    private final JButton disconnectButton = new JButton("Disconnect");
    private final JTextArea chatArea = new JTextArea(18, 52);
    private final JTextField messageField = new JTextField();
    private final JButton sendButton = new JButton("Send");
    private final JLabel statusLabel = new JLabel("Disconnected");
    private final ExecutorService networkExecutor = Executors.newSingleThreadExecutor(
            Thread.ofPlatform().name("chat-ui-network").daemon(true).factory());

    private volatile ChatClient client;

    public ChatClientUI() {
        super("ClassPulse Classroom Chat");
        buildInterface();
        bindActions();
        setConnectedControls(false);
        pack();
        setMinimumSize(getSize());
        setLocationByPlatform(true);
        setDefaultCloseOperation(DISPOSE_ON_CLOSE);
    }

    private void buildInterface() {
        JPanel connectionPanel = new JPanel(new GridBagLayout());
        connectionPanel.setBorder(BorderFactory.createEmptyBorder(8, 8, 4, 8));
        GridBagConstraints constraints = new GridBagConstraints();
        constraints.insets = new Insets(2, 4, 2, 4);
        constraints.gridx = 0;
        constraints.gridy = 0;

        addConnectionField(connectionPanel, constraints, "Server:", hostField);
        addConnectionField(connectionPanel, constraints, "Port:", portField);
        addConnectionField(connectionPanel, constraints, "Username:", usernameField);
        connectionPanel.add(connectButton, constraints);
        constraints.gridx++;
        connectionPanel.add(disconnectButton, constraints);

        chatArea.setEditable(false);
        chatArea.setLineWrap(true);
        chatArea.setWrapStyleWord(true);
        chatArea.setFocusable(false);
        JScrollPane chatScrollPane = new JScrollPane(chatArea);
        chatScrollPane.setBorder(BorderFactory.createTitledBorder("Classroom messages"));

        JPanel messagePanel = new JPanel(new BorderLayout(6, 0));
        messagePanel.setBorder(BorderFactory.createEmptyBorder(4, 8, 4, 8));
        messagePanel.add(messageField, BorderLayout.CENTER);
        messagePanel.add(sendButton, BorderLayout.EAST);

        JPanel statusPanel = new JPanel(new FlowLayout(FlowLayout.LEFT));
        statusPanel.setBorder(BorderFactory.createEmptyBorder(0, 8, 6, 8));
        statusPanel.add(new JLabel("Status:"));
        statusPanel.add(statusLabel);

        JPanel southPanel = new JPanel(new BorderLayout());
        southPanel.add(messagePanel, BorderLayout.CENTER);
        southPanel.add(statusPanel, BorderLayout.SOUTH);

        setLayout(new BorderLayout());
        add(connectionPanel, BorderLayout.NORTH);
        add(chatScrollPane, BorderLayout.CENTER);
        add(southPanel, BorderLayout.SOUTH);
    }

    private static void addConnectionField(
            JPanel panel, GridBagConstraints constraints, String label, JTextField field) {
        panel.add(new JLabel(label), constraints);
        constraints.gridx++;
        panel.add(field, constraints);
        constraints.gridx++;
    }

    private void bindActions() {
        connectButton.addActionListener(event -> connect());
        disconnectButton.addActionListener(event -> disconnect());
        sendButton.addActionListener(event -> sendMessage());
        messageField.addActionListener(event -> sendMessage());
        addWindowListener(new WindowAdapter() {
            @Override
            public void windowClosed(WindowEvent event) {
                ChatClient activeClient = client;
                if (activeClient != null) {
                    networkExecutor.execute(activeClient::disconnect);
                }
                networkExecutor.shutdown();
            }
        });
    }

    private void connect() {
        final int port;
        try {
            port = Integer.parseInt(portField.getText().trim());
            if (port < 1 || port > 65_535) {
                throw new NumberFormatException();
            }
        } catch (NumberFormatException exception) {
            showError("Port must be a number between 1 and 65535");
            return;
        }

        String host = hostField.getText();
        String username = usernameField.getText();
        connectButton.setEnabled(false);
        setStatus("Connecting...", new Color(180, 110, 0));

        new SwingWorker<ChatClient, Void>() {
            @Override
            protected ChatClient doInBackground() throws Exception {
                ChatClient newClient = new ChatClient(ChatClientUI.this);
                newClient.connect(host, port, username);
                return newClient;
            }

            @Override
            protected void done() {
                try {
                    client = get();
                    setConnectedControls(true);
                    messageField.requestFocusInWindow();
                } catch (Exception exception) {
                    setConnectedControls(false);
                    Throwable cause = exception.getCause() == null ? exception : exception.getCause();
                    setStatus("Connection failed", Color.RED.darker());
                    showError(cause.getMessage() == null ? "Unable to connect" : cause.getMessage());
                }
            }
        }.execute();
    }

    private void disconnect() {
        ChatClient activeClient = client;
        disconnectButton.setEnabled(false);
        if (activeClient != null) {
            networkExecutor.execute(activeClient::disconnect);
        }
    }

    private void sendMessage() {
        ChatClient activeClient = client;
        if (activeClient == null || !activeClient.isConnected()) {
            return;
        }
        final String message;
        try {
            message = ChatProtocol.validateMessage(messageField.getText());
        } catch (IllegalArgumentException exception) {
            showError(exception.getMessage());
            return;
        }
        messageField.setText("");
        networkExecutor.execute(() -> {
            try {
                activeClient.sendMessage(message);
            } catch (IOException | IllegalStateException exception) {
                showError("Unable to send message: " + exception.getMessage());
            }
        });
    }

    private void setConnectedControls(boolean connected) {
        hostField.setEnabled(!connected);
        portField.setEnabled(!connected);
        usernameField.setEnabled(!connected);
        connectButton.setEnabled(!connected);
        disconnectButton.setEnabled(connected);
        messageField.setEnabled(connected);
        sendButton.setEnabled(connected);
    }

    private void appendMessage(String message) {
        runOnEdt(() -> {
            chatArea.append(message + System.lineSeparator());
            chatArea.setCaretPosition(chatArea.getDocument().getLength());
        });
    }

    private void setStatus(String status, Color color) {
        runOnEdt(() -> {
            statusLabel.setText(status);
            statusLabel.setForeground(color);
        });
    }

    private void showError(String message) {
        runOnEdt(() -> JOptionPane.showMessageDialog(
                this, message, "ClassPulse Chat", JOptionPane.ERROR_MESSAGE));
    }

    private static void runOnEdt(Runnable action) {
        if (SwingUtilities.isEventDispatchThread()) {
            action.run();
        } else {
            SwingUtilities.invokeLater(action);
        }
    }

    @Override
    public void onConnected(String username) {
        setStatus("Connected as " + username, new Color(0, 120, 0));
    }

    @Override
    public void onMessage(String username, String message) {
        appendMessage(username + ": " + message);
    }

    @Override
    public void onSystemMessage(String message) {
        appendMessage("[System] " + message);
    }

    @Override
    public void onDisconnected(String reason) {
        runOnEdt(() -> {
            client = null;
            setConnectedControls(false);
            setStatus(reason, Color.RED.darker());
        });
    }

    @Override
    public void onError(String message, Throwable cause) {
        appendMessage("[Error] " + message);
    }

    public static void main(String[] args) {
        SwingUtilities.invokeLater(() -> new ChatClientUI().setVisible(true));
    }
}
