package com.classpulse.reactions;

import com.classpulse.common.ui.ClassPulseTheme;
import javax.swing.BorderFactory;
import javax.swing.DefaultListModel;
import javax.swing.JButton;
import javax.swing.JFrame;
import javax.swing.JLabel;
import javax.swing.JList;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JSpinner;
import javax.swing.JSplitPane;
import javax.swing.JTextArea;
import javax.swing.JTextField;
import javax.swing.SpinnerNumberModel;
import javax.swing.SwingUtilities;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Font;
import java.awt.GridLayout;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.SocketException;
import java.text.SimpleDateFormat;
import java.util.Date;

/**
 * Java Swing User Interface for ClassPulse UDP Reactions.
 */
public class ReactionUI extends JFrame implements ReactionEventListener {

    private final JTextField displayNameField;
    private final JSpinner portSpinner;
    private final JButton startButton;
    private final JButton stopButton;
    private final JLabel statusIndicator;

    private final DefaultListModel<String> participantListModel;
    private final JList<String> participantList;

    private final JTextArea reactionFeedArea;
    private final JPanel emojiPanel;
    private final JButton[] emojiButtons;

    private final JTextField peerHostField;
    private final JSpinner peerPortSpinner;
    private final JButton addPeerButton;

    private ReactionClientManager clientManager;
    private final SimpleDateFormat timeFormat = new SimpleDateFormat("HH:mm:ss");

    public ReactionUI() {
        super("ClassPulse – UDP Reactions & Status");
        setDefaultCloseOperation(JFrame.DISPOSE_ON_CLOSE);
        setSize(920, 660);
        setMinimumSize(new Dimension(780, 560));
        setLocationRelativeTo(null);
        getContentPane().setBackground(ClassPulseTheme.BACKGROUND);

        // Top Control Panel (Display Name, Port, Start/Stop, Status Indicator)
        JPanel topPanel = new JPanel(new FlowLayout(FlowLayout.LEFT, 10, 8));
        topPanel.setBackground(ClassPulseTheme.CARD);
        topPanel.setBorder(ClassPulseTheme.titledBorder("Participant & Network Configuration"));

        topPanel.add(new JLabel("Display Name:"));
        displayNameField = new JTextField("Student" + (int) (Math.random() * 900 + 100), 12);
        ClassPulseTheme.styleInput(displayNameField);
        topPanel.add(displayNameField);

        topPanel.add(new JLabel("Local Port:"));
        portSpinner = new JSpinner(new SpinnerNumberModel(ReactionConstants.DEFAULT_PORT, 0, 65535, 1));
        topPanel.add(portSpinner);

        startButton = new JButton("Start / Connect");
        ClassPulseTheme.stylePrimaryButton(startButton);
        startButton.addActionListener(e -> onStartClicked());
        topPanel.add(startButton);

        stopButton = new JButton("Disconnect");
        ClassPulseTheme.styleDangerButton(stopButton);
        stopButton.setEnabled(false);
        stopButton.addActionListener(e -> onStopClicked());
        topPanel.add(stopButton);

        statusIndicator = new JLabel("● OFFLINE");
        statusIndicator.setForeground(ClassPulseTheme.ERROR);
        statusIndicator.setFont(ClassPulseTheme.font(Font.BOLD, 13));
        topPanel.add(statusIndicator);

        // Center Split Pane: Participants List (Left) and Reaction Feed (Right)
        participantListModel = new DefaultListModel<>();
        participantList = new JList<>(participantListModel);
        participantList.setFont(ClassPulseTheme.font(Font.PLAIN, 13));
        participantList.setBackground(ClassPulseTheme.SURFACE_SUBTLE);
        JScrollPane participantScroll = new JScrollPane(participantList);
        participantScroll.setBorder(ClassPulseTheme.titledBorder("Online Participants"));
        participantScroll.setPreferredSize(new Dimension(220, 300));

        // Reaction Feed
        reactionFeedArea = new JTextArea();
        reactionFeedArea.setEditable(false);
        ClassPulseTheme.styleTextArea(reactionFeedArea, true);
        JScrollPane feedScroll = new JScrollPane(reactionFeedArea);
        feedScroll.setBorder(ClassPulseTheme.titledBorder("Live Reactions Feed"));

        JSplitPane splitPane = new JSplitPane(JSplitPane.HORIZONTAL_SPLIT, participantScroll, feedScroll);
        splitPane.setDividerLocation(240);

        // Emoji Reactions Bar
        emojiPanel = new JPanel(new GridLayout(1, ReactionConstants.SUPPORTED_EMOJIS.length, 6, 6));
        emojiPanel.setBackground(ClassPulseTheme.CARD);
        emojiPanel.setBorder(ClassPulseTheme.titledBorder("Send Reaction (Click Emoji)"));
        emojiButtons = new JButton[ReactionConstants.SUPPORTED_EMOJIS.length];

        for (int i = 0; i < ReactionConstants.SUPPORTED_EMOJIS.length; i++) {
            String emoji = ReactionConstants.SUPPORTED_EMOJIS[i];
            JButton btn = new JButton(emoji);
            btn.setFont(new Font("Segoe UI Emoji", Font.PLAIN, 24));
            ClassPulseTheme.styleSecondaryButton(btn);
            btn.setFont(new Font("Segoe UI Emoji", Font.PLAIN, 24));
            btn.setPreferredSize(new Dimension(56, 48));
            btn.setEnabled(false);
            btn.addActionListener(e -> onEmojiClicked(emoji));
            emojiButtons[i] = btn;
            emojiPanel.add(btn);
        }

        // Direct Peer Discovery Bar
        JPanel peerDiscoveryPanel = new JPanel(new FlowLayout(FlowLayout.LEFT, 10, 5));
        peerDiscoveryPanel.setBackground(ClassPulseTheme.CARD);
        peerDiscoveryPanel.setBorder(ClassPulseTheme.titledBorder("Direct Peer Connect (Optional)"));

        peerDiscoveryPanel.add(new JLabel("Peer IP:"));
        peerHostField = new JTextField("127.0.0.1", 10);
        ClassPulseTheme.styleInput(peerHostField);
        peerDiscoveryPanel.add(peerHostField);

        peerDiscoveryPanel.add(new JLabel("Peer Port:"));
        peerPortSpinner = new JSpinner(new SpinnerNumberModel(ReactionConstants.DEFAULT_PORT, 1, 65535, 1));
        peerDiscoveryPanel.add(peerPortSpinner);

        addPeerButton = new JButton("Connect Peer");
        ClassPulseTheme.styleSecondaryButton(addPeerButton);
        addPeerButton.setEnabled(false);
        addPeerButton.addActionListener(e -> onAddPeerClicked());
        peerDiscoveryPanel.add(addPeerButton);

        // Bottom Container
        JPanel bottomContainer = new JPanel(new BorderLayout(5, 5));
        bottomContainer.setBackground(ClassPulseTheme.BACKGROUND);
        bottomContainer.add(emojiPanel, BorderLayout.CENTER);
        bottomContainer.add(peerDiscoveryPanel, BorderLayout.SOUTH);

        // Add to main frame
        ((javax.swing.JComponent) getContentPane()).setBorder(
                BorderFactory.createEmptyBorder(14, 14, 14, 14));
        getContentPane().setLayout(new BorderLayout(10, 10));
        getContentPane().add(topPanel, BorderLayout.NORTH);
        getContentPane().add(splitPane, BorderLayout.CENTER);
        getContentPane().add(bottomContainer, BorderLayout.SOUTH);

        // Graceful window closing
        addWindowListener(new java.awt.event.WindowAdapter() {
            @Override
            public void windowClosing(java.awt.event.WindowEvent e) {
                if (clientManager != null && clientManager.isActive()) {
                    clientManager.stop();
                }
            }
        });
    }

    private void onStartClicked() {
        String name = displayNameField.getText().trim();
        try {
            ReactionProtocol.validateDisplayName(name);
        } catch (IllegalArgumentException ex) {
            JOptionPane.showMessageDialog(this, ex.getMessage(), "Invalid Display Name", JOptionPane.WARNING_MESSAGE);
            return;
        }

        int port = (Integer) portSpinner.getValue();

        try {
            clientManager = new ReactionClientManager(name, port);
            clientManager.addListener(this);
            clientManager.start();

            int actualPort = clientManager.getBoundPort();
            portSpinner.setValue(actualPort);

            displayNameField.setEnabled(false);
            portSpinner.setEnabled(false);
            startButton.setEnabled(false);
            stopButton.setEnabled(true);
            addPeerButton.setEnabled(true);
            setEmojiButtonsEnabled(true);

            statusIndicator.setText("● ONLINE (Port " + actualPort + ")");
            statusIndicator.setForeground(ClassPulseTheme.SUCCESS);

            logFeed("System: Connected as '" + name + "' on UDP port " + actualPort);

        } catch (SocketException ex) {
            JOptionPane.showMessageDialog(this,
                    "Failed to bind UDP socket on port " + port + ": " + ex.getMessage(),
                    "Network Error", JOptionPane.ERROR_MESSAGE);
        }
    }

    private void onStopClicked() {
        if (clientManager != null) {
            clientManager.stop();
        }

        displayNameField.setEnabled(true);
        portSpinner.setEnabled(true);
        startButton.setEnabled(true);
        stopButton.setEnabled(false);
        addPeerButton.setEnabled(false);
        setEmojiButtonsEnabled(false);

        statusIndicator.setText("● OFFLINE");
        statusIndicator.setForeground(ClassPulseTheme.ERROR);
        participantListModel.clear();
        logFeed("System: Disconnected and released UDP socket.");
    }

    private void onEmojiClicked(String emoji) {
        if (clientManager != null && clientManager.isActive()) {
            try {
                clientManager.sendReaction(emoji);
            } catch (Exception ex) {
                logFeed("Error sending reaction: " + ex.getMessage());
            }
        }
    }

    private void onAddPeerClicked() {
        if (clientManager == null || !clientManager.isActive()) {
            return;
        }
        String host = peerHostField.getText().trim();
        int port = (Integer) peerPortSpinner.getValue();
        try {
            InetAddress addr = InetAddress.getByName(host);
            clientManager.addDirectPeer(new InetSocketAddress(addr, port));
            logFeed("System: Sent discovery packet to peer " + host + ":" + port);
        } catch (Exception ex) {
            JOptionPane.showMessageDialog(this, "Invalid peer address: " + ex.getMessage(),
                    "Peer Error", JOptionPane.ERROR_MESSAGE);
        }
    }

    private void setEmojiButtonsEnabled(boolean enabled) {
        for (JButton btn : emojiButtons) {
            btn.setEnabled(enabled);
        }
    }

    private void logFeed(String line) {
        String timestamp = timeFormat.format(new Date());
        reactionFeedArea.append("[" + timestamp + "] " + line + "\n");
        reactionFeedArea.setCaretPosition(reactionFeedArea.getDocument().getLength());
    }

    // ReactionEventListener implementation with Swing EDT dispatch

    @Override
    public void onReactionReceived(ReactionPacket packet, InetSocketAddress senderAddress) {
        SwingUtilities.invokeLater(() -> {
            logFeed(packet.getDisplayName() + " reacted: " + packet.getPayload());
        });
    }

    @Override
    public void onParticipantJoined(Participant participant) {
        SwingUtilities.invokeLater(() -> {
            String label = participant.getDisplayName() + " (" + participant.getAddress().getPort() + ")";
            if (!participantListModel.contains(label)) {
                participantListModel.addElement(label);
            }
            logFeed("Participant joined: " + participant.getDisplayName() + " [" + participant.getAddress() + "]");
        });
    }

    @Override
    public void onParticipantUpdated(Participant participant) {
        // Participant heartbeat refreshed
    }

    @Override
    public void onParticipantLeft(Participant participant, String reason) {
        SwingUtilities.invokeLater(() -> {
            String label = participant.getDisplayName() + " (" + participant.getAddress().getPort() + ")";
            participantListModel.removeElement(label);
            logFeed("Participant left (" + reason + "): " + participant.getDisplayName());
        });
    }

    @Override
    public void onStatusMessage(String message) {
        SwingUtilities.invokeLater(() -> logFeed("Status: " + message));
    }

    @Override
    public void onError(String errorMessage, Throwable cause) {
        SwingUtilities.invokeLater(() -> logFeed("Warning: " + errorMessage));
    }

    public static void main(String[] args) {
        SwingUtilities.invokeLater(() -> {
            ReactionUI ui = new ReactionUI();
            ui.setVisible(true);
        });
    }

    // Package-private getters for UI state verification in headless or unit tests
    JTextField getDisplayNameField() {
        return displayNameField;
    }

    JSpinner getPortSpinner() {
        return portSpinner;
    }

    JButton getStartButton() {
        return startButton;
    }

    JButton getStopButton() {
        return stopButton;
    }

    JLabel getStatusIndicator() {
        return statusIndicator;
    }

    DefaultListModel<String> getParticipantListModel() {
        return participantListModel;
    }

    JTextArea getReactionFeedArea() {
        return reactionFeedArea;
    }

    JButton[] getEmojiButtons() {
        return emojiButtons;
    }

    ReactionClientManager getClientManager() {
        return clientManager;
    }
}
