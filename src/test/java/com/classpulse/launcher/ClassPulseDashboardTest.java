package com.classpulse.launcher;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;

import java.util.concurrent.atomic.AtomicReference;
import javax.swing.SwingUtilities;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

class ClassPulseDashboardTest {
    private ModuleCoordinator coordinator;

    @AfterEach
    void closeCoordinator() {
        if (coordinator != null) {
            coordinator.close();
        }
    }

    @Test
    void initializesAllActionsOnTheEventDispatchThread() throws Exception {
        coordinator = new ModuleCoordinator(0, 0, 0);
        AtomicReference<ClassPulseDashboard> dashboard = new AtomicReference<>();
        SwingUtilities.invokeAndWait(() -> dashboard.set(new ClassPulseDashboard(coordinator)));

        assertNotNull(dashboard.get());
        assertEquals(3, dashboard.get().getActionCount(ModuleDefinition.CHAT));
        assertEquals(1, dashboard.get().getActionCount(ModuleDefinition.REACTIONS));
        assertEquals(3, dashboard.get().getActionCount(ModuleDefinition.QUIZ));
        assertEquals(1, dashboard.get().getActionCount(ModuleDefinition.RESOURCES));
        assertEquals(3, dashboard.get().getActionCount(ModuleDefinition.FEEDBACK));
    }
}
