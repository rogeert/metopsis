package com.metopsis.cli.protocol;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFileAttributeView;
import java.nio.file.attribute.PosixFilePermissions;

/** Lets others into a test folder. */
final class OpenFolder {

    private OpenFolder() {}

    static void letEveryoneIn(Path folder) throws IOException, InterruptedException {
        if (Files.getFileAttributeView(folder, PosixFileAttributeView.class) != null) {
            Files.setPosixFilePermissions(folder, PosixFilePermissions.fromString("rwxr-x---"));
            return;
        }
        // The group "everyone" has another name in some languages, but this number in all of them.
        Process process = new ProcessBuilder("icacls", folder.toString(), "/grant", "*S-1-1-0:(RX)")
                .redirectErrorStream(true)
                .redirectOutput(ProcessBuilder.Redirect.DISCARD)
                .start();
        assertThat(process.waitFor()).isZero();
    }
}
