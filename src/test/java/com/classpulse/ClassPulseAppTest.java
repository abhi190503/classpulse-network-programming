package com.classpulse;

import com.classpulse.launcher.ClassPulseApp;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;

class ClassPulseAppTest {

    @Test
    void applicationNameIsDefined() {
        assertEquals(
                "ClassPulse - Interactive Classroom Application",
                ClassPulseApp.getApplicationName()
        );
    }

    @Test
    void mainEntryPointRunsCleanly() {
        assertDoesNotThrow(() -> ClassPulseApp.main(new String[0]));
    }
}
