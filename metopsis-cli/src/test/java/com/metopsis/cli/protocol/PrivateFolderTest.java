package com.metopsis.cli.protocol;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class PrivateFolderTest {

    @TempDir
    private Path folder;

    @Test
    void createsAFolderThatPassesTheCheck() throws IOException {
        Path home = folder.resolve("new").resolve("home");

        PrivateFolder.prepare(home);

        assertThatCode(() -> PrivateFolder.check(home)).doesNotThrowAnyException();
        assertThatCode(() -> PrivateFolder.prepare(home)).doesNotThrowAnyException();
        assertThatCode(() -> Files.writeString(home.resolve("file"), "x")).doesNotThrowAnyException();
    }

    @Test
    void refusesAFile() throws IOException {
        Path file = Files.writeString(folder.resolve("file"), "");

        assertThatExceptionOfType(UnsafeFolderException.class).isThrownBy(() -> PrivateFolder.prepare(file));
    }

    @Test
    void refusesAFolderThatOthersCanEnter() throws IOException, InterruptedException {
        Path open = folder.resolve("open");
        PrivateFolder.prepare(open);
        OpenFolder.letEveryoneIn(open);

        assertThatExceptionOfType(UnsafeFolderException.class).isThrownBy(() -> PrivateFolder.prepare(open));
    }
}
