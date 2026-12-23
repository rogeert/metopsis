package com.metopsis.engine;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.net.URISyntaxException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;

/** Requirement FR-025: only core starts and ends processes. */
class ProcessUseTest {

    /** Also the start of the names of ProcessBuilder and ProcessHandle, as class files spell them. */
    private static final String PROCESS = "java/lang/Process";

    @Test
    void theEngineUsesNoProcessClasses() throws IOException, URISyntaxException {
        Path classes = Path.of(JobEngine.class.getProtectionDomain().getCodeSource().getLocation().toURI());
        List<Path> files;
        try (Stream<Path> all = Files.walk(classes)) {
            files = all.filter(file -> file.toString().endsWith(".class")).toList();
        }

        assertThat(files).hasSizeGreaterThan(10);
        for (Path file : files) {
            assertThat(Files.readString(file, StandardCharsets.ISO_8859_1)).as("%s", file).doesNotContain(PROCESS);
        }
    }
}
