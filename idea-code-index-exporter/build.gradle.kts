plugins {
    id("java")
    id("org.jetbrains.intellij.platform")
}

group = "com.codex"
version = "0.1.0"

dependencies {
    intellijPlatform {
        intellijIdeaCommunity("2025.2")
        bundledPlugin("com.intellij.java")
    }
    testImplementation("org.junit.jupiter:junit-jupiter:5.10.3")
    testRuntimeOnly("junit:junit:4.13.2")
}

intellijPlatform {
    pluginConfiguration {
        name = "Code Index Exporter"
        version = project.version.toString()
        ideaVersion {
            sinceBuild = "252"
        }
    }
}

java {
    toolchain {
        languageVersion.set(JavaLanguageVersion.of(21))
    }
}

tasks.test {
    useJUnitPlatform()
}
