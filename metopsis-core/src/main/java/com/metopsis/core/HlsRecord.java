package com.metopsis.core;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Stream;
import java.util.zip.CRC32;

/**
 * The folders of a package, as comment lines. Folders can be called anything, so without them nobody could tell which
 * belong to the package and may be deleted with it. A finished package has them in its master playlist, any other in a
 * file of their own.
 *
 * @param folders relative to the package, and what is in them
 */
record HlsRecord(Map<String, HlsLayout.Content> folders) {

    /** The checksum of the lines after it comes behind it. */
    private static final String TITLE = "# Metopsis HLS package 1, checksum ";
    private static final String COMMENT = "# ";
    private static final String LINE_BREAK = "\n";
    private static final String SEPARATOR = " ";

    /** The comment sign, the content and the name. */
    private static final int PARTS = 3;

    /** Far more than any film needs. */
    private static final int MOST_BYTES = 1_000_000;

    /** There is a list, but not as Metopsis wrote it. */
    static final class DamagedException extends Exception {

        private static final long serialVersionUID = 1L;
    }

    /** Players ignore them. */
    List<String> lines() {
        List<String> names = folders.entrySet().stream()
                .map(folder -> COMMENT + folder.getValue().text() + SEPARATOR + folder.getKey()).toList();
        return Stream.concat(Stream.of(TITLE + checksum(names)), names.stream()).toList();
    }

    /** Also with the folders of another one. */
    HlsRecord with(HlsRecord other) {
        Map<String, HlsLayout.Content> all = new LinkedHashMap<>(folders);
        all.putAll(other.folders);
        return new HlsRecord(all);
    }

    boolean hasAllOf(HlsRecord other) {
        return folders.entrySet().containsAll(other.folders.entrySet());
    }

    /** Whether a line of a master playlist belongs to a list of folders. */
    static boolean isPart(String line) {
        return line.startsWith(TITLE) || contentIn(line.split(SEPARATOR, PARTS)).isPresent();
    }

    /** Notices a change by hand, such as another name for a folder everywhere in a playlist. No help against intent. */
    private static String checksum(List<String> names) {
        CRC32 sum = new CRC32();
        sum.update(String.join(LINE_BREAK, names).getBytes(StandardCharsets.US_ASCII));
        return HexFormat.of().toHexDigits((int) sum.getValue());
    }

    /** Writes a file of its own, completely or not at all. */
    void write(Path folder) throws IOException {
        Path unfinished = folder.resolve(HlsLayout.UNFINISHED_RECORD);
        Files.writeString(unfinished, String.join(LINE_BREAK, lines()) + LINE_BREAK);
        Files.move(unfinished, folder.resolve(HlsLayout.RECORD), StandardCopyOption.ATOMIC_MOVE);
    }

    /**
     * Finds the list in a file. Every name is checked again, so that no list can lead out of the package. Other lines
     * and the kind of line breaks don't matter.
     *
     * @return empty if there is none
     * @throws DamagedException if lines are missing, added or changed
     */
    static Optional<HlsRecord> in(Path file) throws IOException, DamagedException {
        List<String> lines = textOf(file).lines().map(String::stripTrailing).toList();
        List<String> titles = lines.stream().filter(line -> line.startsWith(TITLE)).toList();
        if (titles.isEmpty()) {
            return Optional.empty();
        }
        Map<String, HlsLayout.Content> folders = new LinkedHashMap<>();
        for (String line : lines) {
            String[] parts = line.split(SEPARATOR, PARTS);
            Optional<HlsLayout.Content> content = contentIn(parts);
            if (content.isPresent() && (HlsFolderName.problemWith(parts[2]).isPresent()
                    || folders.put(parts[2], content.get()) != null)) {
                throw new DamagedException();
            }
        }
        HlsRecord record = new HlsRecord(folders);
        if (folders.isEmpty() || !titles.equals(List.of(record.lines().getFirst()))) {
            throw new DamagedException();
        }
        return Optional.of(record);
    }

    /** Of a line such as {@code # media audio/en}. */
    private static Optional<HlsLayout.Content> contentIn(String[] parts) {
        return parts.length == PARTS && parts[0].equals(COMMENT.strip())
                ? HlsLayout.Content.of(parts[1]) : Optional.empty();
    }

    /** The list has only ASCII, so it can be read whatever else is in the file. */
    private static String textOf(Path file) throws IOException, DamagedException {
        try (InputStream in = Files.newInputStream(file)) {
            byte[] bytes = in.readNBytes(MOST_BYTES + 1);
            if (bytes.length > MOST_BYTES) {
                throw new DamagedException();
            }
            return new String(bytes, StandardCharsets.ISO_8859_1);
        }
    }
}
