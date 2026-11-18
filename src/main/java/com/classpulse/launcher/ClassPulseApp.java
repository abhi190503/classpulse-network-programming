package com.classpulse.launcher;

/**
 * Minimal entry point for the ClassPulse Interactive Classroom Application foundation.
 */
public final class ClassPulseApp {

    private static final String APPLICATION_NAME = "ClassPulse - Interactive Classroom Application";

    private ClassPulseApp() {
        // Utility / entry-point class
    }

    public static String getApplicationName() {
        return APPLICATION_NAME;
    }

    public static void main(String[] args) {
        System.out.println(APPLICATION_NAME + " (Foundation Ready)");
    }
}
