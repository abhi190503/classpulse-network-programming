package com.classpulse.resources;

import com.classpulse.common.ui.ClassPulseTheme;
import java.awt.BorderLayout;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Font;
import java.awt.GridLayout;
import java.awt.event.ActionEvent;
import javax.swing.BorderFactory;
import javax.swing.JButton;
import javax.swing.JFrame;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JTextArea;
import javax.swing.JTextField;
import javax.swing.SwingWorker;

/** Responsive Swing interface for the URL/DNS Learning Resource Hub. */
public final class ResourceHubFrame extends JFrame {
    private final JTextField urlField = new JTextField("https://docs.oracle.com/en/java/");
    private final JButton analyzeButton = new JButton("Analyze Resource");
    private final JButton clearButton = new JButton("Clear");
    private final JLabel statusLabel = new JLabel("Enter a learning resource URL to begin.");
    private final JTextArea urlInformation = outputArea();
    private final JTextArea dnsInformation = outputArea();
    private final JTextArea availabilityInformation = outputArea();
    private final ResourceAnalyzer analyzer = new ResourceAnalyzer();
    private long requestVersion;
    private SwingWorker<ResourceAnalysisResult, Void> activeWorker;

    public ResourceHubFrame() {
        super("ClassPulse - URL/DNS Learning Resource Hub");
        setDefaultCloseOperation(JFrame.EXIT_ON_CLOSE);
        setMinimumSize(new Dimension(720, 640));
        setLocationByPlatform(true);

        JPanel root = new JPanel(new BorderLayout(12, 12));
        root.setBackground(ClassPulseTheme.BACKGROUND);
        root.setBorder(BorderFactory.createEmptyBorder(20, 20, 20, 20));
        root.add(createHeader(), BorderLayout.NORTH);
        root.add(createResultsPanel(), BorderLayout.CENTER);
        root.add(statusLabel, BorderLayout.SOUTH);
        setContentPane(root);
        pack();
    }

    private JPanel createHeader() {
        JPanel header = new JPanel(new BorderLayout(8, 8));
        header.setBackground(ClassPulseTheme.CARD);
        header.setBorder(ClassPulseTheme.cardBorder());
        JPanel heading = new JPanel(new GridLayout(2, 1, 0, 3));
        heading.setOpaque(false);
        JLabel title = ClassPulseTheme.label("URL/DNS Learning Resource Hub", 24, Font.BOLD,
                ClassPulseTheme.NAVY);
        heading.add(title);
        heading.add(ClassPulseTheme.label("Inspect URL structure, DNS resolution, and HTTP availability",
                12, Font.PLAIN, ClassPulseTheme.SECONDARY_TEXT));
        header.add(heading, BorderLayout.NORTH);

        JPanel inputPanel = new JPanel(new BorderLayout(8, 0));
        inputPanel.setOpaque(false);
        inputPanel.add(new JLabel("Enter Learning Resource URL:"), BorderLayout.WEST);
        ClassPulseTheme.styleInput(urlField);
        inputPanel.add(urlField, BorderLayout.CENTER);
        header.add(inputPanel, BorderLayout.CENTER);

        JPanel controls = new JPanel(new FlowLayout(FlowLayout.LEFT, 10, 0));
        controls.setOpaque(false);
        ClassPulseTheme.stylePrimaryButton(analyzeButton);
        ClassPulseTheme.styleSecondaryButton(clearButton);
        analyzeButton.addActionListener(this::analyzeResource);
        clearButton.addActionListener(this::clearResults);
        controls.add(analyzeButton);
        controls.add(clearButton);
        header.add(controls, BorderLayout.SOUTH);
        return header;
    }

    private JPanel createResultsPanel() {
        JPanel results = new JPanel(new GridLayout(3, 1, 0, 10));
        results.setBackground(ClassPulseTheme.BACKGROUND);
        results.add(section("URL INFORMATION", urlInformation));
        results.add(section("DNS INFORMATION", dnsInformation));
        results.add(section("NETWORK AVAILABILITY", availabilityInformation));
        return results;
    }

    private static JPanel section(String title, JTextArea area) {
        JPanel panel = new JPanel(new BorderLayout());
        panel.setBackground(ClassPulseTheme.CARD);
        panel.setBorder(ClassPulseTheme.titledBorder(title));
        panel.add(new JScrollPane(area), BorderLayout.CENTER);
        return panel;
    }

    private static JTextArea outputArea() {
        JTextArea area = new JTextArea();
        area.setEditable(false);
        area.setLineWrap(true);
        area.setWrapStyleWord(true);
        ClassPulseTheme.styleTextArea(area, true);
        return area;
    }

    private void analyzeResource(ActionEvent event) {
        final long submittedVersion = ++requestVersion;
        setCheckingState(true);
        activeWorker = new SwingWorker<>() {
            @Override
            protected ResourceAnalysisResult doInBackground() {
                return analyzer.analyze(urlField.getText());
            }

            @Override
            protected void done() {
                if (submittedVersion != requestVersion || isCancelled()) {
                    return;
                }
                try {
                    displayResult(get());
                    statusLabel.setText("Analysis complete.");
                } catch (Exception exception) {
                    statusLabel.setText("Unexpected error while analyzing the resource.");
                    availabilityInformation.setText("Error Details: " + exception.getMessage());
                } finally {
                    if (submittedVersion == requestVersion) {
                        setCheckingState(false);
                    }
                }
            }
        };
        activeWorker.execute();
    }

    private void clearResults(ActionEvent event) {
        requestVersion++;
        if (activeWorker != null) {
            activeWorker.cancel(true);
        }
        urlField.setText("");
        urlInformation.setText("");
        dnsInformation.setText("");
        availabilityInformation.setText("");
        setCheckingState(false);
        statusLabel.setText("Cleared. Enter another learning resource URL.");
        urlField.requestFocusInWindow();
    }

    private void displayResult(ResourceAnalysisResult result) {
        urlInformation.setText(ResourceResultFormatter.urlInformation(result));
        dnsInformation.setText(ResourceResultFormatter.dnsInformation(result));
        availabilityInformation.setText(ResourceResultFormatter.availabilityInformation(result));
    }

    private void setCheckingState(boolean checking) {
        analyzeButton.setEnabled(!checking);
        clearButton.setEnabled(true);
        statusLabel.setText(checking ? "Checking URL, DNS, and network availability..." : statusLabel.getText());
    }
}
