package com.metopsis.cli.menu;

import com.metopsis.cli.protocol.Locations;
import com.metopsis.cli.protocol.MediaSummary;
import java.nio.file.Files;
import java.nio.file.Path;

/**
 * An input that the user picked, and what is in it.
 *
 * @param outputFolder where new files go: next to the input, or the current folder if the input is an address or
 *     nothing can be written there
 * @param outputName the name of new files without their ending
 */
record Picked(String location, MediaSummary media, Path outputFolder, String outputName) {

    /** What an address can have, but a file name can't. */
    private static final String NOT_IN_NAMES = "[\\\\/:*?\"<>|]";

    /** New files are called like the input. */
    Picked(String location, MediaSummary media, Path outputFolder) {
        this(location, media, outputFolder, nameLike(location));
    }

    private static String nameLike(String location) {
        String name = Locations.nameOf(location).replaceAll(NOT_IN_NAMES, "_");
        int dot = name.lastIndexOf('.');
        return dot > 0 ? name.substring(0, dot) : name;
    }

    /** The same input, but new files get this folder and name. */
    Picked withOutput(Path folder, String name) {
        return new Picked(location, media, folder, name);
    }

    boolean isFilm() {
        return media.picture().isPresent();
    }

    boolean hasSound() {
        return media.soundTracks() > 0;
    }

    /** Asks the disk, so only in the background. */
    static Picked of(String location, MediaSummary media) {
        return new Picked(location, media, outputFolderFor(location));
    }

    private static Path outputFolderFor(String location) {
        if (!Locations.isAddress(location)) {
            Path folder = Path.of(location).getParent();
            if (folder != null && Files.isWritable(folder)) {
                return folder;
            }
        }
        return Path.of("").toAbsolutePath();
    }

    /** The output with this ending, which can begin with something like {@code -phone}. */
    Path output(String ending) {
        return outputFolder.resolve(outputName + ending);
    }
}
