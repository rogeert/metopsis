package com.metopsis.core;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/** The master playlist of a finished package, to which tracks are added. Lines that nobody asked to change stay. */
final class HlsMaster {

    private static final String VERSION = "#EXT-X-VERSION:";
    private static final String TAG_START = "#";
    private static final String LINE_BREAK = "\n";
    private static final String YES = "YES";
    private static final String NO = "NO";

    private final List<String> lines;

    HlsMaster(String text) {
        lines = new ArrayList<>(text.lines().map(String::stripTrailing).filter(line -> !HlsRecord.isPart(line))
                .toList());
    }

    /** Whether there is nothing to play. */
    boolean isEmpty() {
        return lines.stream().noneMatch(line -> line.startsWith(HlsTag.VARIANT));
    }

    /** Whether players can find a track in this folder. */
    boolean lists(String folder) {
        return isVariant(folder) || trackIn(folder) >= 0;
    }

    /** Whether the folder has a track that players can choose, not a size of the picture. */
    boolean hasTrack(String folder) {
        return trackIn(folder) >= 0;
    }

    /** The folders with sound. */
    List<String> audioFolders() {
        return Stream.concat(
                        tracks(HlsPlaylists.AUDIO).flatMap(track -> track.get("URI").stream()),
                        tracks(HlsPlaylists.AUDIO).anyMatch(track -> track.get("URI").isEmpty())
                                ? addresses() : Stream.of())
                .filter(address -> address.endsWith(HlsLayout.address("", HlsLayout.PLAYLIST)))
                .map(address -> address.substring(0, address.lastIndexOf(HlsFolderName.SEPARATOR)))
                .distinct().toList();
    }

    void requireVersion(int least) {
        lines.replaceAll(line -> line.startsWith(VERSION)
                ? VERSION + Math.max(least, Integer.parseInt(line.substring(VERSION.length()).strip())) : line);
    }

    /** Adds a track in the place of the one in the same folder, or behind the others of its type. */
    void add(HlsTag track, String folder) {
        String type = track.get("TYPE").orElseThrow();
        int old = trackIn(folder);
        Optional<HlsTag> replaced = old < 0 ? Optional.empty() : Optional.of(read(old));
        if (replaced.isPresent()) {
            lines.remove(old);
        }
        List<HlsTag> others = tracks(type).toList();
        groupOf(type).ifPresent(group -> track.quoted("GROUP-ID", group));
        track.quoted("NAME", unique(track.get("NAME").orElseThrow(), others));
        boolean isDefault = replaced.isPresent()
                ? replaced.get().get("DEFAULT").equals(Optional.of(YES))
                : type.equals(HlsPlaylists.AUDIO) && others.isEmpty();
        track.plain("DEFAULT", isDefault ? YES : NO);
        if (replaced.isPresent() && replaced.get().get("URI").isEmpty()) {
            track.without("URI");
        }
        lines.add(replaced.isPresent() ? old : placeFor(type), track.toString());
        String group = track.get("GROUP-ID").orElseThrow();
        lines.replaceAll(line -> line.startsWith(HlsTag.VARIANT) && HlsTag.read(HlsTag.VARIANT, line).get(type)
                .isEmpty()
                ? HlsTag.read(HlsTag.VARIANT, line).quoted(type, group).toString() : line);
    }

    /**
     * Counts new sound in what players choose by their connection.
     *
     * @param morePeak how much higher the highest rate of any audio track is now
     * @param moreAverage the same for the average
     */
    void countSound(Set<String> codecs, long morePeak, long moreAverage) {
        Optional<String> group = groupOf(HlsPlaylists.AUDIO);
        lines.replaceAll(line -> {
            if (!line.startsWith(HlsTag.VARIANT)) {
                return line;
            }
            HlsTag variant = HlsTag.read(HlsTag.VARIANT, line);
            if (!variant.get(HlsPlaylists.AUDIO).equals(group)) {
                return line;
            }
            addTo(variant, "BANDWIDTH", morePeak);
            addTo(variant, "AVERAGE-BANDWIDTH", moreAverage);
            Stream<String> known = variant.get("CODECS").stream().flatMap(all -> Stream.of(all.split(",")));
            return variant.quoted("CODECS", Stream.concat(known, codecs.stream()).distinct()
                    .collect(Collectors.joining(","))).toString();
        });
    }

    private static void addTo(HlsTag variant, String name, long more) {
        variant.get(name).map(Long::parseLong).ifPresent(rate -> variant.plain(name, rate + more));
    }

    /** With this list of folders at the end. */
    String textWith(HlsRecord record) {
        return Stream.concat(lines.stream(), record.lines().stream())
                .collect(Collectors.joining(LINE_BREAK, "", LINE_BREAK));
    }

    /** Such as {@code AUDIO="audio"}, which players find the tracks by. */
    private Optional<String> groupOf(String type) {
        return lines.stream().filter(line -> line.startsWith(HlsTag.VARIANT))
                .flatMap(line -> HlsTag.read(HlsTag.VARIANT, line).get(type).stream())
                .findFirst();
    }

    /** Behind the last of its type, sound before subtitles, and all before what they belong to. */
    private int placeFor(String type) {
        int last = -1;
        int firstOther = -1;
        for (int i = 0; i < lines.size(); i++) {
            if (isTrack(i) && read(i).get("TYPE").equals(Optional.of(type))) {
                last = i;
            } else if (firstOther < 0 && (lines.get(i).startsWith(HlsTag.VARIANT)
                    || isTrack(i) && type.equals(HlsPlaylists.AUDIO))) {
                firstOther = i;
            }
        }
        return last >= 0 ? last + 1 : firstOther;
    }

    /** The line of the track in this folder; -1 if there is none. */
    private int trackIn(String folder) {
        String address = HlsLayout.address(folder, HlsLayout.PLAYLIST);
        for (int i = 0; i < lines.size(); i++) {
            if (isTrack(i)) {
                Optional<String> uri = read(i).get("URI");
                // With sound only, the first track has its address as a variant instead.
                if (uri.isPresent() ? uri.get().equals(address)
                        : read(i).get("TYPE").equals(Optional.of(HlsPlaylists.AUDIO)) && isVariant(folder)) {
                    return i;
                }
            }
        }
        return -1;
    }

    private boolean isVariant(String folder) {
        return addresses().anyMatch(HlsLayout.address(folder, HlsLayout.PLAYLIST)::equals);
    }

    private Stream<String> addresses() {
        return lines.stream().filter(line -> !line.isBlank() && !line.startsWith(TAG_START));
    }

    private boolean isTrack(int line) {
        return lines.get(line).startsWith(HlsTag.TRACK);
    }

    private HlsTag read(int line) {
        return HlsTag.read(HlsTag.TRACK, lines.get(line));
    }

    private Stream<HlsTag> tracks(String type) {
        return lines.stream().filter(line -> line.startsWith(HlsTag.TRACK)).map(line -> HlsTag.read(HlsTag.TRACK, line))
                .filter(track -> track.get("TYPE").equals(Optional.of(type)));
    }

    private static String unique(String name, List<HlsTag> others) {
        Set<String> taken = new HashSet<>();
        others.forEach(track -> track.get("NAME").ifPresent(taken::add));
        return HlsTrack.unique(name, taken);
    }
}
