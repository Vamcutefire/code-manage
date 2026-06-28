package org.example.smartcustomer.service.analysis;

import org.example.smartcustomer.config.CodeIndexConfig;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class DtoFieldResolverTest {

    @TempDir
    Path tempDir;

    @Test
    void extractsRequestDtoFieldsFromCodeIndex() throws Exception {
        Path index = tempDir.resolve("code_index.json");
        Files.writeString(index, "{"
            + "\"files\":[{\"classes\":[{"
            + "\"qualifiedName\":\"com.example.RealAvRequest\","
            + "\"fields\":["
            + "{\"name\":\"flightNo\",\"type\":\"String\"},"
            + "{\"name\":\"orgAirport\",\"type\":\"String\"}"
            + "]}]}]}");

        CodeIndexConfig config = new CodeIndexConfig();
        config.setCodeIndexPath(index.toString());

        DtoFieldResolver resolver = new DtoFieldResolver(config);

        List<DtoFieldResolver.DtoField> fields = resolver.resolveFields("com.example.RealAvRequest");

        assertEquals(2, fields.size());
        assertTrue(fields.stream().anyMatch(field -> "flightNo".equals(field.getName())));
        assertTrue(fields.stream().anyMatch(field -> "orgAirport".equals(field.getName())));
    }
}
