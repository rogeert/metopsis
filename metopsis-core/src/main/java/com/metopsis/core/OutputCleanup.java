package com.metopsis.core;

import com.metopsis.core.RunResult.Ending;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.function.BooleanSupplier;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Deletes the files that a failed command has made, and no others. They didn't exist before the start, and FFmpeg opens
 * its outputs before it reports progress, and only if there is no file. So one that is there then is its own.
 */
final class OutputCleanup implements FFmpegRun.Completion {

    private static final Logger LOG = LoggerFactory.getLogger(OutputCleanup.class);

    /** @param key tells files with the same name apart; empty on Windows, where nobody can replace an open file */
    private record OwnFile(Path path, Optional<Object> key) {}

    private final List<Path> outputs;

    /** Written when FFmpeg reports for the first time, and read once everything it wrote was handled. */
    private volatile List<OwnFile> own = List.of();

    /** @param outputs files that didn't exist before the start, and that FFmpeg doesn't replace */
    OutputCleanup(List<Path> outputs) {
        this.outputs = outputs;
    }

    @Override
    public void outputsAreOpen() {
        List<OwnFile> found = new ArrayList<>();
        outputs.forEach(output -> look(output).ifPresent(found::add));
        own = List.copyOf(found);
    }

    @Override
    public void run(Ending ending, BooleanSupplier isAbandoned) {
        // Nothing was wrong, so nothing is left to do.
    }

    @Override
    public void failed() {
        for (OwnFile file : own) {
            if (look(file.path).equals(Optional.of(file))) {
                delete(file.path);
            }
        }
    }

    /** Empty for a link, which was there before the start. */
    private static Optional<OwnFile> look(Path path) {
        try {
            BasicFileAttributes found =
                    Files.readAttributes(path, BasicFileAttributes.class, LinkOption.NOFOLLOW_LINKS);
            return found.isRegularFile()
                    ? Optional.of(new OwnFile(path, Optional.ofNullable(found.fileKey()))) : Optional.empty();
        } catch (IOException e) {
            return Optional.empty();
        }
    }

    private static void delete(Path file) {
        try {
            Files.deleteIfExists(file);
            LOG.debug("Deleted {}, which a failed run had begun.", file);
        } catch (IOException e) {
            LOG.warn("Could not delete {}, which a failed run had begun.", file, e);
        }
    }
}
