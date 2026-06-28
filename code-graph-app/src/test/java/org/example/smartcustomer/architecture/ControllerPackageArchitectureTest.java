package org.example.smartcustomer.architecture;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Set;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.assertEquals;

class ControllerPackageArchitectureTest {

    @Test
    void onlyConversationEntryControllersStayInControllerPackage() throws IOException {
        Path controllerDir = Path.of("src/main/java/org/example/smartcustomer/controller");

        Set<String> controllers = Files.list(controllerDir)
            .filter(path -> path.getFileName().toString().endsWith("Controller.java"))
            .map(path -> path.getFileName().toString())
            .collect(Collectors.toSet());

        assertEquals(Set.of("ChatController.java", "HybridRagController.java"), controllers);
    }
}
