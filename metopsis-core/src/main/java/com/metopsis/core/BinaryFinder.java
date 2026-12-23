package com.metopsis.core;

import java.io.File;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;
import java.util.function.UnaryOperator;
import java.util.stream.Stream;

/** Finds the executables of FFmpeg and ffprobe. */
final class BinaryFinder {

    static final String HOME_VARIABLE = "METOPSIS_FFMPEG_HOME";

    private static final String PATH_VARIABLE = "PATH";
    private static final String BIN_FOLDER = "bin";
    private static final String QUOTE = "\"";

    private static final String HOW_TO_FIX = "Install FFmpeg and add it to the PATH, set " + HOME_VARIABLE
            + " to its folder, or call FFmpeg.in(folder).";

    private BinaryFinder() {}

    /**
     * Looks in the usual places.
     *
     * @param environment gives the value of an environment variable, or null
     */
    static Binaries find(UnaryOperator<String> environment) {
        String home = environment.apply(HOME_VARIABLE);
        if (home != null && !home.isBlank()) {
            return in(toPath(home).orElseThrow(() -> new FFmpegUnavailableException(
                            HOME_VARIABLE + " is not a valid folder: " + home + "\nSet it to the folder of FFmpeg.")),
                    HOME_VARIABLE + " points to ");
        }
        SearchPath path = SearchPath.of(environment.apply(PATH_VARIABLE));
        return new Binaries(path.find(Tool.FFMPEG), path.find(Tool.FFPROBE));
    }

    /** Looks only in this folder and its {@code bin} folder. */
    static Binaries in(Path folder) {
        return in(folder, "FFmpeg was expected in ");
    }

    private static Binaries in(Path givenFolder, String origin) {
        // A bare program name would be looked up on the PATH.
        Path folder = givenFolder.toAbsolutePath();
        return Stream.of(folder, folder.resolve(BIN_FOLDER))
                .map(candidate -> new Binaries(
                        candidate.resolve(Tool.FFMPEG.fileName()), candidate.resolve(Tool.FFPROBE.fileName())))
                .filter(Binaries::exist)
                .findFirst()
                .orElseThrow(() -> new FFmpegUnavailableException(origin + folder + ", but neither it"
                        + " nor its " + BIN_FOLDER + " folder has both " + Tool.FFMPEG.fileName() + " and "
                        + Tool.FFPROBE.fileName() + ".\nUse the folder that holds these two files."));
    }

    /** Windows allows quotes around a folder in the PATH. */
    private static Optional<Path> toPath(String text) {
        try {
            return Optional.of(Path.of(text.replace(QUOTE, "").strip()));
        } catch (InvalidPathException e) {
            return Optional.empty();
        }
    }

    private static boolean isProgram(Path file) {
        return Files.isRegularFile(file) && Files.isExecutable(file);
    }

    /**
     * The folders of the PATH.
     *
     * @param ignored the number of relative folders, which are left out: they depend on where the program runs
     */
    private record SearchPath(List<Path> folders, long ignored) {

        private static final int MOST_NAMED = 10;
        private static final String NEW_ITEM = "\n  ";

        static SearchPath of(String variable) {
            List<Path> all = variable == null
                    ? List.of()
                    : Arrays.stream(variable.split(File.pathSeparator))
                            .filter(folder -> !folder.isBlank())
                            .flatMap(folder -> toPath(folder).stream())
                            .toList();
            List<Path> absolute = all.stream().filter(Path::isAbsolute).toList();
            return new SearchPath(absolute, all.size() - absolute.size());
        }

        Path find(Tool tool) {
            return folders.stream()
                    .map(folder -> folder.resolve(tool.fileName()))
                    .filter(BinaryFinder::isProgram)
                    .findFirst()
                    .orElseThrow(() -> new FFmpegUnavailableException("Could not find " + tool.fileName() + ". "
                            + HOME_VARIABLE + " is not set, and it is in none of the " + folders.size()
                            + " folders of the PATH" + describe() + "\n" + HOW_TO_FIX));
        }

        private String describe() {
            StringBuilder text = new StringBuilder(folders.isEmpty() ? "." : ":");
            folders.stream().limit(MOST_NAMED).forEach(folder -> text.append(NEW_ITEM).append(folder));
            if (folders.size() > MOST_NAMED) {
                text.append(NEW_ITEM).append("and ").append(folders.size() - MOST_NAMED).append(" more");
            }
            if (ignored > 0) {
                text.append("\nRelative folders in the PATH are ignored: ").append(ignored).append(".");
            }
            return text.toString();
        }
    }

    /** Where the two programs are. */
    record Binaries(Path ffmpeg, Path ffprobe) {

        private boolean exist() {
            return isProgram(ffmpeg) && isProgram(ffprobe);
        }
    }
}
