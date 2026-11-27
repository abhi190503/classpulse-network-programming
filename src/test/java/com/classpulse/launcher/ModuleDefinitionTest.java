package com.classpulse.launcher;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Arrays;
import java.util.Set;
import java.util.stream.Collectors;
import org.junit.jupiter.api.Test;

class ModuleDefinitionTest {
    @Test
    void definesEveryNetworkingModuleAndAssignedEndpoint() {
        assertEquals(5, ModuleDefinition.values().length);
        Set<String> endpoints = Arrays.stream(ModuleDefinition.values())
                .map(ModuleDefinition::endpoint)
                .collect(Collectors.toSet());
        assertTrue(endpoints.contains("5001/TCP"));
        assertTrue(endpoints.contains("5002/UDP"));
        assertTrue(endpoints.contains("5003/TCP"));
        assertTrue(endpoints.contains("Outbound network (5004 only in tests)"));
        assertTrue(endpoints.contains("5005/TLS-TCP"));
    }
}
