package org.example.smartcustomer.service.analysis;

import org.example.smartcustomer.config.CodeIndexConfig;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertTrue;

class SourceResolverTest {

    @TempDir
    Path tempDir;

    @Test
    void readsFullMethodBodyFromCodeIndexLineRange() throws Exception {
        Path source = tempDir.resolve("src/main/java/com/example/Demo.java");
        Files.createDirectories(source.getParent());
        Files.writeString(source, String.join("\n",
            "package com.example;",
            "class Demo {",
            "  void query() {",
            "    if (true) {",
            "      System.out.println(\"full body\");",
            "    }",
            "  }",
            "}"));

        Path index = tempDir.resolve("code_index.json");
        Files.writeString(index, "{"
            + "\"projectBasePath\":\"" + tempDir.toString().replace("\\", "\\\\") + "\","
            + "\"files\":[{\"classes\":[{\"methods\":[{"
            + "\"id\":\"com.example.Demo#query()\","
            + "\"file\":\"src/main/java/com/example/Demo.java\","
            + "\"startLine\":3,\"endLine\":7"
            + "}]}]}]}");

        CodeIndexConfig config = new CodeIndexConfig();
        config.setCodeIndexPath(index.toString());

        SourceResolver resolver = new SourceResolver(config);

        String code = resolver.resolveMethodSource("com.example.Demo#query()");

        assertTrue(code.contains("void query()"));
        assertTrue(code.contains("System.out.println(\"full body\")"));
        assertTrue(code.contains("}"));
    }
}
