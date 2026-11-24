package com.classpulse.feedback;

import javax.imageio.ImageIO;
import javax.net.ssl.SSLContext;
import javax.swing.JFrame;
import javax.swing.SwingUtilities;
import javax.swing.UIManager;
import java.awt.AWTException;
import java.awt.Component;
import java.awt.Container;
import java.awt.Graphics2D;
import java.awt.GraphicsEnvironment;
import java.awt.Point;
import java.awt.Robot;
import java.awt.event.InputEvent;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;

/**
 * Manual desktop proof using the real development identity, production panel,
 * verified TLS client, and server. It is deliberately not an automatic JUnit test.
 * Run after loading Use-DevelopmentTls.ps1 and compiling tests:
 * java -cp "target/test-classes;target/classes" com.classpulse.feedback.VerifySwingWorkflow
 * The --render-only option creates a headless layout preview without making a TLS claim.
 */
public final class VerifySwingWorkflow {

    private static final String OK = "OK: Feedback received securely.";
    private static final String FEEDBACK = "Desktop Swing workflow verification.";

    private VerifySwingWorkflow() {
    }

    public static void main(String[] args) throws Exception {
        if (args.length == 1 && "--render-only".equals(args[0])) {
            renderPreview();
            return;
        }
        if (args.length != 0) {
            throw new IllegalArgumentException("Usage: VerifySwingWorkflow [--render-only]");
        }
        if (GraphicsEnvironment.isHeadless()) {
            throw new IllegalStateException("The visible workflow needs an interactive desktop. Use --render-only for layout review.");
        }
        Robot robot;
        try {
            robot = new Robot();
            robot.setAutoWaitForIdle(true);
        } catch (AWTException exception) {
            throw new IllegalStateException("Desktop automation is unavailable; run this check in an interactive desktop session.", exception);
        }

        char[] password = requiredEnvironment("CLASSPULSE_TLS_KEYSTORE_PASSWORD").toCharArray();
        SSLContext context;
        try {
            context = SecureFeedbackServer.createSslContext(
                    Path.of(requiredEnvironment("CLASSPULSE_TLS_KEYSTORE")), password);
        } finally {
            Arrays.fill(password, '\0');
        }
        // The default panel sender independently loads its client truststore environment.
        requiredEnvironment("CLASSPULSE_TLS_TRUSTSTORE");
        requiredEnvironment("CLASSPULSE_TLS_TRUSTSTORE_PASSWORD");

        ByteArrayOutputStream serverOutput = new ByteArrayOutputStream();
        CountDownLatch listening = new CountDownLatch(1);
        ExecutorService executor = Executors.newSingleThreadExecutor();
        try (PrintStream captured = new PrintStream(serverOutput, true, StandardCharsets.UTF_8) {
                 @Override
                 public void println(String message) {
                     super.println(message);
                     if (message.startsWith("ClassPulse secure feedback server listening")) {
                         listening.countDown();
                     }
                 }
             };
             SecureFeedbackServer server = new SecureFeedbackServer(context, 0,
                     SecureFeedbackServer.DEFAULT_CLIENT_TIMEOUT_MILLIS, captured, captured)) {
            Future<?> serving = executor.submit(() -> {
                server.serve();
                return null;
            });
            WindowState window = null;
            try {
                require(listening.await(5, TimeUnit.SECONDS), "The verification TLS server did not start.");
                CountDownLatch completed = new CountDownLatch(1);
                CountDownLatch opened = new CountDownLatch(1);
                window = onEdt(() -> createWindow(server.getPort(), completed, opened));
                WindowState visibleWindow = window;
                onEdt(() -> {
                    visibleWindow.frame().setVisible(true);
                    visibleWindow.frame().toFront();
                    visibleWindow.frame().requestFocus();
                    return null;
                });
                require(opened.await(5, TimeUnit.SECONDS), "The Swing window did not open.");
                robot.waitForIdle();

                Point buttonCenter = onEdt(() -> {
                    Point point = visibleWindow.panel().sendButton().getLocationOnScreen();
                    point.translate(visibleWindow.panel().sendButton().getWidth() / 2,
                            visibleWindow.panel().sendButton().getHeight() / 2);
                    return point;
                });
                robot.mouseMove(buttonCenter.x, buttonCenter.y);
                robot.mousePress(InputEvent.BUTTON1_DOWN_MASK);
                robot.mouseRelease(InputEvent.BUTTON1_DOWN_MASK);
                robot.waitForIdle();
                require(completed.await(45, TimeUnit.SECONDS), "The Swing UI did not finish the verification request.");

                String connection = onEdt(() -> {
                    SecureFeedbackUI panel = visibleWindow.panel();
                    require(OK.equals(panel.statusLabel().getText()),
                            "The Swing UI did not confirm feedback: " + panel.statusLabel().getText());
                    require(panel.connectionLabel().getText().startsWith("Verified TLSv1."),
                            "The UI did not show a verified TLS session.");
                    require(panel.feedbackArea().getText().isEmpty(), "Successful feedback was not cleared.");
                    require(!panel.isSending() && panel.sendButton().isEnabled(),
                            "The UI did not restore its controls after sending.");
                    visibleWindow.frame().toFront();
                    return panel.connectionLabel().getText();
                });
                require(serverOutput.toString(StandardCharsets.UTF_8).contains("Private feedback: " + FEEDBACK),
                        "The TLS server did not receive the exact message entered in the Swing UI.");

                robot.waitForIdle();
                Path screenshot = Path.of("target", "feedback-ui-workflow.png").toAbsolutePath();
                Files.createDirectories(screenshot.getParent());
                // Render the verified live panel so desktop overlays or other applications cannot enter the image.
                BufferedImage confirmedPanel = onEdt(() -> {
                    SecureFeedbackUI panel = visibleWindow.panel();
                    BufferedImage image = new BufferedImage(panel.getWidth(), panel.getHeight(), BufferedImage.TYPE_INT_RGB);
                    Graphics2D graphics = image.createGraphics();
                    try {
                        panel.printAll(graphics);
                    } finally {
                        graphics.dispose();
                    }
                    return image;
                });
                require(ImageIO.write(confirmedPanel, "png", screenshot.toFile()),
                        "No PNG writer was available for the verified UI image.");
                System.out.println("PASS: Student Swing UI -> verified TLS client -> TLS server -> feedback received -> Swing confirmation.");
                System.out.println(connection);
                System.out.println("Server received: " + FEEDBACK);
                System.out.println("Swing confirmation: " + OK);
                System.out.println("Verified UI image: " + screenshot);
            } finally {
                if (window != null) {
                    WindowState closingWindow = window;
                    onEdt(() -> {
                        closingWindow.frame().dispose();
                        return null;
                    });
                }
                server.close();
                serving.get(5, TimeUnit.SECONDS);
            }
        } finally {
            executor.shutdownNow();
            require(executor.awaitTermination(5, TimeUnit.SECONDS), "The verification server thread did not terminate.");
        }
    }

    private static WindowState createWindow(int port, CountDownLatch completed, CountDownLatch opened) {
        useSystemLookAndFeel();
        SecureFeedbackUI panel = new SecureFeedbackUI();
        panel.hostField().setText("localhost");
        panel.portField().setText(Integer.toString(port));
        panel.feedbackArea().setText(FEEDBACK);
        panel.statusLabel().addPropertyChangeListener("text", event -> {
            String message = (String) event.getNewValue();
            if (!"Ready to send.".equals(message) && !"Connecting and sending securely...".equals(message)) {
                completed.countDown();
            }
        });
        JFrame frame = new JFrame("ClassPulse - Private Feedback - Workflow Check");
        frame.setDefaultCloseOperation(JFrame.DISPOSE_ON_CLOSE);
        frame.setContentPane(panel);
        frame.getRootPane().setDefaultButton(panel.sendButton());
        frame.addWindowListener(new WindowAdapter() {
            @Override public void windowOpened(WindowEvent event) { opened.countDown(); }
            @Override public void windowClosed(WindowEvent event) { completed.countDown(); }
        });
        frame.pack();
        frame.setLocationRelativeTo(null);
        // This temporary test window must stay above other windows for a real Robot click/capture.
        frame.setAlwaysOnTop(true);
        return new WindowState(frame, panel);
    }

    private static void renderPreview() throws Exception {
        Path preview = Path.of("target", "feedback-ui-preview.png").toAbsolutePath();
        Files.createDirectories(preview.getParent());
        BufferedImage image = onEdt(() -> {
            useSystemLookAndFeel();
            SecureFeedbackUI panel = new SecureFeedbackUI((host, port, text) -> {
                throw new IllegalStateException("The layout preview never submits feedback.");
            });
            panel.feedbackArea().setText("Please explain the TLS handshake again.");
            panel.setSize(panel.getPreferredSize());
            layoutRecursively(panel);
            BufferedImage rendered = new BufferedImage(panel.getWidth(), panel.getHeight(), BufferedImage.TYPE_INT_RGB);
            Graphics2D graphics = rendered.createGraphics();
            try {
                panel.printAll(graphics);
            } finally {
                graphics.dispose();
            }
            return rendered;
        });
        require(ImageIO.write(image, "png", preview.toFile()), "No PNG writer was available for the layout preview.");
        System.out.println("Layout preview only; no TLS connection was made: " + preview);
    }

    private static void layoutRecursively(Container parent) {
        parent.doLayout();
        for (Component child : parent.getComponents()) {
            if (child instanceof Container container) {
                layoutRecursively(container);
            }
        }
    }

    private static void useSystemLookAndFeel() {
        try {
            UIManager.setLookAndFeel(UIManager.getSystemLookAndFeelClassName());
        } catch (Exception exception) {
            // Retain the standard Swing theme when the native theme is unavailable.
        }
    }

    private static <T> T onEdt(Callable<T> action) throws Exception {
        FutureTask<T> task = new FutureTask<>(action);
        SwingUtilities.invokeAndWait(task);
        return task.get();
    }

    private static String requiredEnvironment(String name) {
        String value = System.getenv(name);
        if (value == null || value.isBlank()) {
            throw new IllegalStateException("Load Use-DevelopmentTls.ps1 first; missing " + name);
        }
        return value;
    }

    private static void require(boolean condition, String message) {
        if (!condition) {
            throw new IllegalStateException(message);
        }
    }

    private record WindowState(JFrame frame, SecureFeedbackUI panel) {
    }
}
