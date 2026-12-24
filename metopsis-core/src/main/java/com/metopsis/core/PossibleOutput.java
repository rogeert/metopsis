package com.metopsis.core;

import com.metopsis.core.NumberedName.PercentSigns;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Stream;

/**
 * An output of a command, to find out which of its files exist. FFmpeg itself keeps an existing file only if the output
 * is a single one, but not the files of a numbered name or a playlist.
 *
 * @param options those of {@link #READ} that belong to it, with their values
 * @param target what FFmpeg would write
 * @param isSure whether it is an output at all, and not the value of an option
 */
record PossibleOutput(Map<Flag, String> options, String target, boolean isSure) {

    /** The options that decide which files FFmpeg makes. */
    static final Set<Flag> READ = Set.of(
            Flag.FORMAT, Flag.FIRST_PICTURE_NUMBER, Flag.NUMBERS_FROM_TIME, Flag.NAMES_FROM_TIME,
            Flag.ONE_PICTURE_FILE, Flag.FIRST_PART_NUMBER, Flag.PARTS_START_AGAIN, Flag.LIST_OF_PARTS,
            Flag.HLS_SEGMENT_FILES);

    /**
     * Endings that stand for one file, even with a number in the name. FFmpeg makes a series of files for every kind of
     * picture, and its help doesn't list them all. So any other ending counts as a picture: that can refuse a run that
     * would do no harm, but never lose a file.
     */
    static final Set<String> SINGLE_FILE_ENDINGS = Set.of(
            "3gp", "aac", "ac3", "aiff", "apng", "avi", "caf", "eac3", "flac", "flv", "gif", "h264", "h265", "hevc",
            "m2ts", "m3u8", "m4a", "m4b", "m4v", "mka", "mkv", "mov", "mp2", "mp3", "mp4", "mpd", "mpeg", "mpg", "mts",
            "mxf", "nut", "oga", "ogg", "ogv", "opus", "ts", "vob", "w64", "wav", "webm", "wma", "wmv", "y4m");

    /** FFmpeg replaces a playlist without asking. */
    private static final Set<String> PLAYLIST_ENDINGS = Set.of("m3u8", "mpd");
    private static final Set<String> PLAYLIST_FORMATS = Set.of("hls", "dash");

    private static final String PICTURES = "image2";
    private static final Set<String> PARTS = Set.of("segment", "ssegment", "stream_segment");

    /** How FFmpeg reads a switch that has a value. */
    private static final Set<String> ON = Set.of("1", "true", "y", "yes", "enable", "enabled", "on");

    private static final long FIRST_PICTURE = 1;
    private static final long FIRST_PART = 0;

    /** @param arguments all of one output, with the target at the end */
    static PossibleOutput of(List<String> arguments) {
        Map<Flag, String> options = new HashMap<>();
        for (int i = 0; i < arguments.size() - 2; i++) {
            String value = arguments.get(i + 1);
            readFlag(arguments.get(i)).ifPresent(flag -> options.put(flag, value));
        }
        return new PossibleOutput(Map.copyOf(options), arguments.getLast(), true);
    }

    static Optional<Flag> readFlag(String option) {
        return READ.stream().filter(flag -> flag.text().equals(option)).findFirst();
    }

    /** @throws java.io.UncheckedIOException if a folder can't be listed */
    static List<Path> existing(Collection<PossibleOutput> outputs) {
        Set<Path> files = new LinkedHashSet<>();
        outputs.forEach(output -> output.existing().forEach(files::add));
        return List.copyOf(files);
    }

    /** Those that FFmpeg itself keeps if they exist, however raw arguments are read. */
    static List<Path> protectedByFFmpeg(Collection<PossibleOutput> outputs) {
        Map<String, List<PossibleOutput>> readings = new LinkedHashMap<>();
        outputs.forEach(output -> readings.computeIfAbsent(output.target, target -> new ArrayList<>()).add(output));
        return readings.values().stream()
                .filter(sameTarget -> sameTarget.stream().allMatch(PossibleOutput::isProtectedByFFmpeg))
                .flatMap(sameTarget -> Arguments.fileOf(sameTarget.getFirst().target).stream())
                .toList();
    }

    private boolean isProtectedByFFmpeg() {
        Optional<String> format = Optional.ofNullable(options.get(Flag.FORMAT));
        String ending = Arguments.fileOf(target).map(PossibleOutput::endingOf).orElse("");
        boolean isSingleFile = format.map(name -> Stream.of(Container.values())
                        .anyMatch(container -> container.ffmpegName().equals(name)))
                .orElseGet(() -> SINGLE_FILE_ENDINGS.contains(ending));
        return isSure && isSingleFile && !PLAYLIST_ENDINGS.contains(ending);
    }

    private Stream<Path> existing() {
        if (formats().contains(Arguments.NULL_FORMAT)) {
            return Stream.empty();
        }
        return Stream.concat(Arguments.fileOf(target).stream().flatMap(this::existingFor), namedParts());
    }

    private Stream<Path> existingFor(Path file) {
        Optional<NumberedName> name = NumberedName.of(file, PercentSigns.JOINED);
        if (name.isPresent() && isSeries(file)) {
            return name.get().existingFrom(firstNumber()).stream();
        }
        // FFmpeg keeps any other single file, and most values of options that name one are only read.
        boolean counts = isSure || name.isPresent() || PLAYLIST_ENDINGS.contains(endingOf(file))
                || formats().stream().anyMatch(PLAYLIST_FORMATS::contains);
        return counts ? existingFile(file) : Stream.empty();
    }

    /** Not a device such as {@code NUL}. */
    private static Stream<Path> existingFile(Path file) {
        return Files.isRegularFile(file) ? Stream.of(file) : Stream.empty();
    }

    /** What the caller named in options of the output. */
    private Stream<Path> namedParts() {
        Stream<Path> list = fileIn(Flag.LIST_OF_PARTS).flatMap(PossibleOutput::existingFile);
        Stream<Path> segments = isOn(Flag.NAMES_FROM_TIME) ? Stream.empty()
                : fileIn(Flag.HLS_SEGMENT_FILES).flatMap(file -> NumberedName.of(file, PercentSigns.KEPT)
                        .map(name -> name.existingFrom(number(Flag.FIRST_PICTURE_NUMBER, FIRST_PART)).stream())
                        .orElseGet(() -> existingFile(file)));
        return Stream.concat(list, segments);
    }

    private Stream<Path> fileIn(Flag option) {
        return Optional.ofNullable(options.get(option)).flatMap(Arguments::fileOf).stream();
    }

    private boolean isSeries(Path file) {
        boolean canBe = options.containsKey(Flag.FORMAT)
                ? formats().contains(PICTURES) || hasParts() : !SINGLE_FILE_ENDINGS.contains(endingOf(file));
        return canBe && !isOn(Flag.NAMES_FROM_TIME) && !isOn(Flag.ONE_PICTURE_FILE);
    }

    /** FFmpeg takes several names for one format, and capital letters. */
    private List<String> formats() {
        return List.of(options.getOrDefault(Flag.FORMAT, "").toLowerCase(Locale.ROOT).split(","));
    }

    private boolean hasParts() {
        return formats().stream().anyMatch(PARTS::contains);
    }

    private static String endingOf(Path file) {
        String name = file.toString();
        return name.substring(name.lastIndexOf('.') + 1).toLowerCase(Locale.ROOT);
    }

    private long firstNumber() {
        if (hasParts()) {
            return options.containsKey(Flag.PARTS_START_AGAIN)
                    ? FIRST_PART : number(Flag.FIRST_PART_NUMBER, FIRST_PART);
        }
        return isOn(Flag.NUMBERS_FROM_TIME) ? 0 : number(Flag.FIRST_PICTURE_NUMBER, FIRST_PICTURE);
    }

    /** If the value can't be read here, every number counts. */
    private long number(Flag option, long otherwise) {
        String value = options.get(option);
        try {
            return value == null ? otherwise : Long.parseLong(value);
        } catch (NumberFormatException e) {
            return 0;
        }
    }

    private boolean isOn(Flag option) {
        return ON.contains(options.getOrDefault(option, "").toLowerCase(Locale.ROOT));
    }
}
