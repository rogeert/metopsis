package com.metopsis.cli;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermissions;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.condition.EnabledOnOs;
import org.junit.jupiter.api.condition.OS;
import org.junit.jupiter.api.io.TempDir;

/** The start script for Linux, with a stand-in for Java that prints the language it gets. */
@Timeout(20)
@EnabledOnOs(OS.LINUX)
class StartScriptTest {

    private static final Path SCRIPT = Path.of("src", "main", "scripts", "metopsis");

    @TempDir
    private Path javaHome;

    /** Otherwise Java can't open files with letters such as ü in their names. */
    @Test
    void choosesUtf8WithoutALanguage() throws Exception {
        assertThat(languageWith(Map.of())).isEqualTo("C.UTF-8");
        assertThat(languageWith(Map.of("LANG", "C"))).isEqualTo("C.UTF-8");
        assertThat(languageWith(Map.of("LC_ALL", "POSIX"))).isEqualTo("C.UTF-8");
    }

    @Test
    void keepsALanguageThatWorks() throws Exception {
        assertThat(languageWith(Map.of("LANG", "C.UTF-8"))).isEqualTo("none");
    }

    private String languageWith(Map<String, String> language) throws IOException, InterruptedException {
        Path java = Files.createDirectories(javaHome.resolve("bin")).resolve("java");
        Files.writeString(java, "#!/bin/sh\necho \"${LC_ALL:-none}\"\n");
        Files.setPosixFilePermissions(java, PosixFilePermissions.fromString("rwx------"));
        ProcessBuilder builder = new ProcessBuilder("sh", SCRIPT.toString()).redirectErrorStream(true);
        Map<String, String> environment = builder.environment();
        environment.keySet().removeIf(name -> name.startsWith("LC_") || name.startsWith("LANG"));
        environment.put("JAVA_HOME", javaHome.toString());
        environment.putAll(language);
        Process script = builder.start();
        String output = new String(script.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        assertThat(script.waitFor()).isZero();
        return output.strip();
    }
}
