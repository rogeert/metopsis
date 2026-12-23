package com.metopsis.cli.service;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.attribute.BasicFileAttributes;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Optional;

/** Size and time of files or a folder, to notice whether somebody made or changed it. */
final class FileMark {

    private FileMark() {}

    /** All sizes together, and the latest time. Empty if there are no files. */
    static Optional<SavedList.Mark> of(List<Path> files) throws IOException {
        Optional<SavedList.Mark> all = Optional.empty();
        for (Path file : files) {
            Optional<SavedList.Mark> one = of(file);
            all = all.isEmpty() ? one : Optional.of(together(all.get(), one));
        }
        return all;
    }

    private static SavedList.Mark together(SavedList.Mark all, Optional<SavedList.Mark> more) {
        return more.map(one -> new SavedList.Mark(
                        all.sizeBytes() + one.sizeBytes(),
                        all.changedAt().isAfter(one.changedAt()) ? all.changedAt() : one.changedAt()))
                .orElse(all);
    }

    /** Empty if there is nothing under this name. A link that leads nowhere counts as something. */
    static Optional<SavedList.Mark> of(Path file) throws IOException {
        BasicFileAttributes found;
        try {
            found = Files.readAttributes(file, BasicFileAttributes.class);
        } catch (IOException e) {
            if (!Files.exists(file, LinkOption.NOFOLLOW_LINKS)) {
                return Optional.empty();
            }
            found = Files.readAttributes(file, BasicFileAttributes.class, LinkOption.NOFOLLOW_LINKS);
        }
        // Saved times have milliseconds only. The size of a folder means nothing.
        Instant changedAt = found.lastModifiedTime().toInstant().truncatedTo(ChronoUnit.MILLIS);
        return Optional.of(new SavedList.Mark(found.isDirectory() ? 0 : found.size(), changedAt));
    }
}
