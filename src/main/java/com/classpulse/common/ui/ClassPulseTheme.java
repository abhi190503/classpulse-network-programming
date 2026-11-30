package com.classpulse.common.ui;

import java.awt.Color;
import java.awt.Font;
import java.awt.Graphics;
import java.awt.Insets;
import java.awt.Rectangle;
import java.beans.PropertyChangeListener;
import javax.swing.BorderFactory;
import javax.swing.AbstractButton;
import javax.swing.JButton;
import javax.swing.JComponent;
import javax.swing.JLabel;
import javax.swing.JTextArea;
import javax.swing.JTextField;
import javax.swing.UIManager;
import javax.swing.border.Border;
import javax.swing.plaf.basic.BasicButtonUI;
import javax.swing.plaf.basic.BasicGraphicsUtils;

/** Shared, dependency-free Swing design system for every ClassPulse window. */
public final class ClassPulseTheme {
    public static final Color NAVY = new Color(0x17, 0x2D, 0x45);
    public static final Color TEAL = new Color(0x00, 0x7D, 0x78);
    public static final Color BACKGROUND = new Color(0xF3, 0xF6, 0xFA);
    public static final Color CARD = Color.WHITE;
    public static final Color TEXT = NAVY;
    public static final Color SECONDARY_TEXT = new Color(0x5C, 0x72, 0x87);
    public static final Color HEADER_SECONDARY = new Color(0xD2, 0xE1, 0xEC);
    public static final Color SUCCESS = new Color(0x16, 0x83, 0x4A);
    public static final Color ERROR = new Color(0xC8, 0x3C, 0x47);
    public static final Color WARNING = new Color(0x9A, 0x5B, 0x00);
    public static final Color BORDER = new Color(0xDC, 0xE4, 0xEC);
    public static final Color SURFACE_SUBTLE = new Color(0xF8, 0xFA, 0xFC);
    public static final Color DISABLED_BACKGROUND = new Color(0xE7, 0xED, 0xF3);
    public static final Color DISABLED_TEXT = new Color(0x43, 0x58, 0x6B);
    public static final Color SELECTED = new Color(0x00, 0x62, 0x9E);

    private static final String BUTTON_KIND = "classpulse.buttonKind";
    private static final String BUTTON_LISTENER = "classpulse.buttonListener";

    private ClassPulseTheme() {
    }

    /** Applies safe shared defaults after the platform look and feel has loaded. */
    public static void applyGlobalDefaults() {
        Font body = font(Font.PLAIN, 13);
        UIManager.put("Label.font", body);
        UIManager.put("Button.font", font(Font.BOLD, 13));
        UIManager.put("TextField.font", body);
        UIManager.put("TextArea.font", body);
        UIManager.put("List.font", body);
        UIManager.put("RadioButton.font", body);
        UIManager.put("TitledBorder.font", font(Font.BOLD, 13));
        UIManager.put("ToolTip.font", font(Font.PLAIN, 12));
    }

    public static Font font(int style, int size) {
        return new Font("Segoe UI", style, size);
    }

    public static Font monospaced(int style, int size) {
        return new Font(Font.MONOSPACED, style, size);
    }

    public static JLabel label(String text, int size, int style, Color color) {
        JLabel label = new JLabel(text);
        label.setFont(font(style, size));
        label.setForeground(color);
        return label;
    }

    public static Border cardBorder() {
        return BorderFactory.createCompoundBorder(
                BorderFactory.createLineBorder(BORDER),
                BorderFactory.createEmptyBorder(16, 18, 16, 18));
    }

    public static Border titledBorder(String title) {
        return BorderFactory.createTitledBorder(
                BorderFactory.createLineBorder(BORDER), title,
                javax.swing.border.TitledBorder.LEADING,
                javax.swing.border.TitledBorder.TOP,
                font(Font.BOLD, 13), TEXT);
    }

    public static void styleInput(JTextField field) {
        field.setFont(font(Font.PLAIN, 13));
        field.setForeground(TEXT);
        field.setBackground(CARD);
        field.setCaretColor(TEXT);
        field.setMargin(new Insets(7, 9, 7, 9));
    }

    public static void styleTextArea(JTextArea area, boolean monospaced) {
        area.setFont(monospaced ? monospaced(Font.PLAIN, 12) : font(Font.PLAIN, 13));
        area.setForeground(TEXT);
        area.setBackground(SURFACE_SUBTLE);
        area.setCaretColor(TEXT);
        area.setMargin(new Insets(10, 10, 10, 10));
    }

    public static void stylePrimaryButton(JButton button) {
        styleButton(button, "primary");
    }

    public static void styleSecondaryButton(JButton button) {
        styleButton(button, "secondary");
    }

    public static void styleDangerButton(JButton button) {
        styleButton(button, "danger");
    }

    private static void styleButton(JButton button, String kind) {
        button.putClientProperty(BUTTON_KIND, kind);
        button.setUI(new ReadableButtonUI());
        button.setFont(font(Font.BOLD, 13));
        button.setMargin(new Insets(9, 16, 9, 16));
        button.setOpaque(true);
        button.setContentAreaFilled(true);
        button.setBorderPainted(true);
        button.setFocusPainted(true);
        if (button.getClientProperty(BUTTON_LISTENER) == null) {
            PropertyChangeListener listener = event -> {
                if ("enabled".equals(event.getPropertyName())) {
                    refreshButton(button);
                }
            };
            button.addPropertyChangeListener(listener);
            button.putClientProperty(BUTTON_LISTENER, listener);
        }
        refreshButton(button);
    }

    public static void refreshButton(JButton button) {
        String kind = String.valueOf(button.getClientProperty(BUTTON_KIND));
        Color background;
        Color foreground;
        Color outline;
        if (!button.isEnabled()) {
            background = DISABLED_BACKGROUND;
            foreground = DISABLED_TEXT;
            outline = BORDER;
        } else if ("danger".equals(kind)) {
            background = ERROR;
            foreground = Color.WHITE;
            outline = ERROR.darker();
        } else if ("secondary".equals(kind)) {
            background = CARD;
            foreground = NAVY;
            outline = BORDER.darker();
        } else {
            background = TEAL;
            foreground = Color.WHITE;
            outline = TEAL.darker();
        }
        button.setBackground(background);
        button.setForeground(foreground);
        button.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createLineBorder(outline),
                BorderFactory.createEmptyBorder(8, 15, 8, 15)));
    }

    public static void setBackground(JComponent component) {
        component.setBackground(BACKGROUND);
    }

    /** Ensures platform look-and-feels cannot replace disabled text with an unreadable color. */
    private static final class ReadableButtonUI extends BasicButtonUI {
        @Override
        protected void paintText(Graphics graphics, AbstractButton button, Rectangle textRect, String text) {
            graphics.setColor(button.getForeground());
            BasicGraphicsUtils.drawStringUnderlineCharAt(graphics, text,
                    button.getDisplayedMnemonicIndex(), textRect.x, textRect.y + graphics.getFontMetrics().getAscent());
        }
    }
}
