package com.classpulse.launcher;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.net.ServerSocket;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

class ModuleCoordinatorTest {
    private ModuleCoordinator coordinator;

    @AfterEach
    void closeCoordinator() {
        if (coordinator != null) {
            coordinator.close();
        }
    }

    @Test
    void repeatedChatStartReusesTheOwnedServerAndStopReleasesIt() throws Exception {
        coordinator = new ModuleCoordinator(0, 0, 0);
        int firstPort = coordinator.startChatServer().get(3, TimeUnit.SECONDS);
        int repeatedPort = coordinator.startChatServer().get(3, TimeUnit.SECONDS);

        assertTrue(firstPort > 0);
        assertEquals(firstPort, repeatedPort);
        coordinator.stopChatServer().get(3, TimeUnit.SECONDS);
        int restartedPort = coordinator.startChatServer().get(3, TimeUnit.SECONDS);
        assertTrue(restartedPort > 0);
    }

    @Test
    void quizServerStartsAndStopsWithoutBlockingTheCaller() throws Exception {
        coordinator = new ModuleCoordinator(0, 0, 0);
        var startup = coordinator.startQuizServer();
        assertTrue(startup.get(3, TimeUnit.SECONDS) > 0);
        coordinator.stopQuizServer().get(3, TimeUnit.SECONDS);
    }

    @Test
    void occupiedChatPortProducesAVisibleStartupFailureInsteadOfStartingAnotherServer() throws Exception {
        try (ServerSocket occupied = new ServerSocket(0)) {
            coordinator = new ModuleCoordinator(occupied.getLocalPort(), 0, 0);
            ExecutionException failure = assertThrows(ExecutionException.class,
                    () -> coordinator.startChatServer().get(3, TimeUnit.SECONDS));
            assertTrue(failure.getCause() instanceof ModuleCoordinator.ServerStartupException);
            assertTrue(failure.getCause().getMessage().contains(Integer.toString(occupied.getLocalPort())));
        }
    }
}
