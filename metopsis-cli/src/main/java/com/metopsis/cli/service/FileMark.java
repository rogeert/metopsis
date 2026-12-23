package com.metopsis.cli.service;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.attribute.BasicFileAttributes;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Optional;

/** Size and time of a file or folder, to notice whether somebody made or changed it. */
final class FileMark {

    private FileMark() {}

    /** Empty if there is nothing under this name. A link that leads nowhere counts as something. */
    static Optional<SavedList.Mark> of(Path file) throws IOException {
        if (!Files.exists(file, LinkOption.NOFOLLOW_LINKS)) {
            return Optional.empty();
        }
        BasicFileAttributes found = Files.exists(file)
                ? Files.readAttributes(file, BasicFileAttributes.class)
                : Files.readAttributes(file, BasicFileAttributes.class, LinkOption.NOFOLLOW_LINKS);
        // Saved times have milliseconds only. The size of a folder means nothing.
        Instant changedAt = found.lastModifiedTime().toInstant().truncatedTo(ChronoUnit.MILLIS);
        return Optional.of(new SavedList.Mark(found.isDirectory() ? 0 : found.size(), changedAt));
    }
}
