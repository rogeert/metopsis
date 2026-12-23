package com.metopsis.cli.menu;

import com.metopsis.cli.protocol.Locations;
import java.io.IOException;
import java.nio.file.DirectoryIteratorException;
import java.nio.file.DirectoryStream;
import java.nio.file.FileSystems;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.BasicFileAttributes;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * What a folder has to offer: the way up, its folders, and its media files, the newest first.
 *
 * @param path empty for the list of drives
 * @param isReadable whether it could be read
 */
record Folder(Optional<Path> path, List<Entry> entries, boolean isReadable) {

    /** The endings of files that FFmpeg usually can read. Others can be typed. */
    private static final Set<String> MEDIA_ENDINGS = Set.of(
            "mp4", "mkv", "mov", "avi", "webm", "m4v", "wmv", "flv", "mpg", "mpeg", "ts", "m2ts", "mts", "3gp", "ogv",
            "vob", "mxf", "wav", "mp3", "flac", "m4a", "aac", "ogg", "oga", "opus", "wma", "aiff", "aif", "mka", "ac3");

    static final String UP = "..";

    /** A drive, a computer in the network, or the root. */
    private static final Pattern LOCATION_BEGIN = Pattern.compile("[A-Za-z]:|\\\\\\\\|/");

    /**
     * One line of the list.
     *
     * @param target empty for the way up to the list of drives
     */
    record Entry(String name, Optional<Path> target, boolean isFolder, long sizeBytes, Instant changedAt) {

        private static Entry folder(String name, Optional<Path> target) {
            return new Entry(name, target, true, 0, Instant.EPOCH);
        }
    }

    static Folder read(Path path) {
        List<Entry> folders = new ArrayList<>();
        List<Entry> files = new ArrayList<>();
        boolean isReadable = true;
        try (DirectoryStream<Path> children = Files.newDirectoryStream(path)) {
            for (Path child : children) {
                addTo(folders, files, child);
            }
        } catch (IOException | DirectoryIteratorException e) {
            isReadable = false;
        }
        folders.sort(Comparator.comparing(Entry::name, String.CASE_INSENSITIVE_ORDER));
        files.sort(Comparator.comparing(Entry::changedAt).reversed()
                // Files that were copied together often have the same time.
                .thenComparing(Entry::name, String.CASE_INSENSITIVE_ORDER));
        List<Entry> entries = new ArrayList<>();
        if (path.getParent() != null || drives().size() > 1) {
            entries.add(Entry.folder(UP, Optional.ofNullable(path.getParent())));
        }
        entries.addAll(folders);
        entries.addAll(files);
        return new Folder(Optional.of(path), List.copyOf(entries), isReadable);
    }

    private static void addTo(List<Entry> folders, List<Entry> files, Path child) {
        try {
            String name = child.getFileName().toString();
            if (name.startsWith(".") || Files.isHidden(child)) {
                return;
            }
            BasicFileAttributes attributes = Files.readAttributes(child, BasicFileAttributes.class);
            if (attributes.isDirectory()) {
                folders.add(Entry.folder(name, Optional.of(child)));
            } else if (isMedia(name)) {
                Instant changedAt = attributes.lastModifiedTime().toInstant();
                files.add(new Entry(name, Optional.of(child), false, attributes.size(), changedAt));
            }
        } catch (IOException e) {
            // It can't be looked at, so it can't be used either.
        }
    }

    static Folder ofDrives() {
        return new Folder(
                Optional.empty(),
                drives().stream().map(drive -> Entry.folder(drive.toString(), Optional.of(drive))).toList(),
                true);
    }

    private static List<Path> drives() {
        List<Path> drives = new ArrayList<>();
        FileSystems.getDefault().getRootDirectories().forEach(drives::add);
        return drives;
    }

    boolean hasMedia() {
        return entries.stream().anyMatch(entry -> !entry.isFolder());
    }

    private static boolean isMedia(String name) {
        int dot = name.lastIndexOf('.');
        return dot >= 0 && MEDIA_ENDINGS.contains(name.substring(dot + 1).toLowerCase(Locale.ROOT));
    }

    /** Whether text is the beginning of a path or an address, and not a part of a name. */
    static boolean isLocation(String text) {
        return Locations.isAddress(text) || LOCATION_BEGIN.matcher(text).lookingAt();
    }
}
