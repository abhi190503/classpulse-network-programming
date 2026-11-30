package com.classpulse.common.ui;

import java.awt.Font;
import java.awt.Color;
import java.util.concurrent.atomic.AtomicReference;
import javax.swing.JButton;
import javax.swing.JTextArea;
import javax.swing.JTextField;
import javax.swing.SwingUtilities;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class ClassPulseThemeTest {

    @Test
    void sharedThemeInitializesAndKeepsButtonLabelsReadableInEveryState() throws Exception {
        AtomicReference<JButton> buttonRef = new AtomicReference<>();
        SwingUtilities.invokeAndWait(() -> {
            ClassPulseTheme.applyGlobalDefaults();
            JButton button = new JButton("Submit Answer");
            ClassPulseTheme.stylePrimaryButton(button);
            buttonRef.set(button);
        });

        JButton button = buttonRef.get();
        assertEquals("Submit Answer", button.getText());
        assertTrue(button.isOpaque());
        assertNotEquals(button.getBackground(), button.getForeground());
        assertTrue(contrastRatio(button.getForeground(), button.getBackground()) >= 4.5);

        SwingUtilities.invokeAndWait(() -> button.setEnabled(false));
        assertEquals("Submit Answer", button.getText());
        assertNotEquals(button.getBackground(), button.getForeground());
        assertEquals(ClassPulseTheme.DISABLED_TEXT, button.getForeground());
        assertTrue(contrastRatio(button.getForeground(), button.getBackground()) >= 4.5);
    }

    @Test
    void inputsAndTechnicalOutputUseConsistentFontsAndColors() throws Exception {
        AtomicReference<JTextField> fieldRef = new AtomicReference<>();
        AtomicReference<JTextArea> areaRef = new AtomicReference<>();
        SwingUtilities.invokeAndWait(() -> {
            JTextField field = new JTextField();
            JTextArea area = new JTextArea();
            ClassPulseTheme.styleInput(field);
            ClassPulseTheme.styleTextArea(area, true);
            fieldRef.set(field);
            areaRef.set(area);
        });

        assertEquals(ClassPulseTheme.TEXT, fieldRef.get().getForeground());
        assertEquals(ClassPulseTheme.SURFACE_SUBTLE, areaRef.get().getBackground());
        assertEquals(Font.MONOSPACED, areaRef.get().getFont().getFamily());
    }

    private static double contrastRatio(Color first, Color second) {
        double lighter = Math.max(luminance(first), luminance(second));
        double darker = Math.min(luminance(first), luminance(second));
        return (lighter + 0.05) / (darker + 0.05);
    }

    private static double luminance(Color color) {
        double red = linear(color.getRed() / 255.0);
        double green = linear(color.getGreen() / 255.0);
        double blue = linear(color.getBlue() / 255.0);
        return 0.2126 * red + 0.7152 * green + 0.0722 * blue;
    }

    private static double linear(double channel) {
        return channel <= 0.04045 ? channel / 12.92 : Math.pow((channel + 0.055) / 1.055, 2.4);
    }
}
