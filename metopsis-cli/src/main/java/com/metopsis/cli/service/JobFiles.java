package com.metopsis.cli.service;

import com.metopsis.cli.protocol.Locations;
import com.metopsis.cli.protocol.NewJob;
import com.metopsis.cli.protocol.Refusal;
import com.metopsis.cli.protocol.Settings;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/** The files that jobs read and make, as the disk has them. */
final class JobFiles {

    private JobFiles() {}

    static Optional<SavedList.Mark> markOf(NewJob wish, Path output) throws RefusedException {
        try {
            return FileMark.of(existingFor(wish.inputs(), wish.settings(), output));
        } catch (IOException e) {
            throw new RefusedException(Refusal.INVALID, output.toString());
        }
    }

    /** What exists of the files that such a job would make. With FFmpeg options, these can be several. */
    static List<Path> existingFor(List<String> inputs, Settings settings, Path output)
            throws RefusedException {
        Set<Path> existing = new LinkedHashSet<>(
                filesOf(settings, output).stream().filter(JobFiles::exists).toList());
        if (settings instanceof Settings.Options options) {
            try {
                existing.addAll(JobCommand.of(inputs.getFirst(), output, options, false).existingOutputs());
            } catch (IllegalArgumentException e) {
                throw new RefusedException(Refusal.INVALID, e.getMessage());
            } catch (UncheckedIOException e) {
                throw new RefusedException(
                        Refusal.INVALID, e.getMessage() + ". Allow listing it, or choose another folder.");
            }
        }
        return List.copyOf(existing);
    }

    /** The files or the folder that such a job makes. */
    static List<Path> filesOf(Settings settings, Path output) throws RefusedException {
        try {
            return RecipeCommands.filesOf(settings, output);
        } catch (IllegalArgumentException e) {
            throw new RefusedException(Refusal.INVALID, e.getMessage());
        }
    }

    static List<String> textsOf(List<Path> files) {
        return files.stream().map(Path::toString).toList();
    }

    /** By the name that the user gave, without addresses. */
    static Map<String, FileIdentity> identitiesOf(List<String> inputs) throws RefusedException {
        Map<String, FileIdentity> identities = new LinkedHashMap<>();
        for (String input : inputs) {
            identityOf(input).ifPresent(identity -> identities.put(input, identity));
        }
        return identities;
    }

    /** Empty for an address. */
    private static Optional<FileIdentity> identityOf(String input) throws RefusedException {
        if (!Locations.isAddress(input)) {
            return Optional.of(FileIdentity.of(fullPath(input)));
        }
        if (!Locations.isNetworkAddress(input)) {
            throw new RefusedException(Refusal.UNKNOWN_ADDRESS, input);
        }
        return Optional.empty();
    }

    /** A link that leads nowhere counts too. */
    static boolean exists(Path file) {
        return Files.exists(file, LinkOption.NOFOLLOW_LINKS);
    }

    static Path fullPath(String text) throws RefusedException {
        try {
            Path path = Path.of(text);
            if (path.isAbsolute() && path.getFileName() != null) {
                return path.normalize();
            }
            throw new RefusedException(Refusal.INVALID, text);
        } catch (InvalidPathException e) {
            throw new RefusedException(Refusal.INVALID, text);
        }
    }
}
