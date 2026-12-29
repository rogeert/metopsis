package com.metopsis.core;

import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.IntStream;

/** Where the tracks of one kind go, such as {@code audio/{language}}. */
record HlsFolderPattern(String text) {

    private static final Pattern PART = Pattern.compile("\\{[^{}/]*}");

    /** Stands for any part while the names around it are checked. */
    private static final String ANY = "x";

    private static final int LONGEST_LANGUAGE = 35;
    private static final String LANGUAGE_PART_SEPARATOR = "-";

    /** For languages whose code is a name that Windows reserves. This is how private codes start. */
    private static final String PRIVATE = "x-";

    private static final String CHANGE = " Change videoFolders, audioFolders or subtitleFolders.";

    /** What a pattern is for. */
    enum Kind {
        VIDEO("video", HlsFolderPart.QUALITY),
        AUDIO("audio", HlsFolderPart.LANGUAGE, HlsFolderPart.NUMBER),
        SUBTITLES("subtitle", HlsFolderPart.LANGUAGE, HlsFolderPart.NUMBER);

        private final String text;
        private final List<HlsFolderPart> parts;

        Kind(String text, HlsFolderPart... parts) {
            this.text = text;
            this.parts = List.of(parts);
        }

        private boolean has(String placeholder) {
            return parts.stream().map(HlsFolderPart::toString).anyMatch(placeholder::equals);
        }

        private String partsForPeople() {
            return parts.stream().map(HlsFolderPart::toString).collect(Collectors.joining(" or "));
        }
    }

    /** @throws IllegalArgumentException if the pattern can't be used for this */
    static HlsFolderPattern of(Kind kind, String text) {
        String subject = "The " + kind.text + " folders \"" + Objects.requireNonNull(text, "pattern") + "\" ";
        Optional<String> unknown = PART.matcher(text).results()
                .map(part -> part.group())
                .filter(part -> !kind.has(part))
                .findFirst();
        if (unknown.isPresent()) {
            throw new IllegalArgumentException(subject + "have " + unknown.get() + ", which Metopsis doesn't know here."
                    + " Use " + kind.partsForPeople() + ".");
        }
        if (kind == Kind.VIDEO && !text.contains(HlsFolderPart.QUALITY.toString())) {
            throw new IllegalArgumentException(subject + "need " + HlsFolderPart.QUALITY + ", because each picture size"
                    + " has its own folder. Use for example \"video/" + HlsFolderPart.QUALITY + "\".");
        }
        HlsFolderName.problemWith(PART.matcher(text).replaceAll(ANY)).ifPresent(problem -> {
            throw new IllegalArgumentException(subject + problem);
        });
        if (text.toLowerCase(Locale.ROOT).startsWith(HlsLayout.PRIVATE_NAMES)) {
            throw new IllegalArgumentException(subject + "can't be used, because Metopsis itself needs names that begin"
                    + " with \"" + HlsLayout.PRIVATE_NAMES + "\".");
        }
        return new HlsFolderPattern(text);
    }

    String folderOf(HlsSize size) {
        return with(HlsFolderPart.QUALITY, HlsLayout.nameOf(size)).text;
    }

    /**
     * A folder for each track of one type. If several would get the same, the later ones get a number behind it.
     *
     * @param tracks all that the film has, whether they are wanted or not, so that a track always gets the same folder
     */
    <S extends MediaStream> Map<S, String> foldersOf(List<S> tracks) {
        Map<S, String> folders = new HashMap<>();
        Set<String> taken = new HashSet<>();
        for (S track : tracks) {
            String folder = with(HlsFolderPart.LANGUAGE, languageOf(track))
                    .with(HlsFolderPart.NUMBER, String.valueOf(folders.size() + 1)).text;
            String candidate = folder;
            for (int i = 2; !taken.add(candidate); i++) {
                candidate = folder + "-" + i;
            }
            folders.put(track, candidate);
        }
        return folders;
    }

    private HlsFolderPattern with(HlsFolderPart part, String value) {
        return new HlsFolderPattern(text.replace(part.toString(), value));
    }

    private static String languageOf(MediaStream track) {
        String code = track.language().flatMap(LanguageCode::of).map(LanguageCode::code).orElse(Tags.UNDEFINED_LANGUAGE)
                .toLowerCase(Locale.ROOT);
        String language = code.length() > LONGEST_LANGUAGE ? code.split(LANGUAGE_PART_SEPARATOR, 2)[0] : code;
        return HlsFolderName.isReserved(language) ? PRIVATE + language : language;
    }

    /**
     * Checks that the folders of a package can be there together.
     *
     * @throws IllegalArgumentException if not
     */
    static void checkTogether(List<String> folders) {
        Map<String, String> known = new HashMap<>();
        Set<String> tracks = new HashSet<>();
        for (String folder : folders) {
            HlsFolderName.problemWith(folder).ifPresent(problem -> {
                throw new IllegalArgumentException("The folder \"" + folder + "\" " + problem);
            });
            if (!tracks.add(folder)) {
                throw new IllegalArgumentException("Two tracks would share the folder \"" + folder + "\"." + CHANGE);
            }
            for (String path : withThoseAround(folder)) {
                String other = known.putIfAbsent(path.toLowerCase(Locale.ROOT), path);
                if (other != null && !other.equals(path)) {
                    throw new IllegalArgumentException("The folders \"" + other + "\" and \"" + path + "\" differ only"
                            + " in capital letters, which Windows and macOS don't tell apart. Write them the same"
                            + " way.");
                }
            }
        }
        for (String folder : folders) {
            withThoseAround(folder).stream().filter(path -> !path.equals(folder) && tracks.contains(path)).findFirst()
                    .ifPresent(around -> {
                        throw new IllegalArgumentException("The folder \"" + folder + "\" would be inside \"" + around
                                + "\", which has a track of its own." + CHANGE);
                    });
        }
    }

    /** Such as {@code a}, {@code a/b} and {@code a/b/c}. */
    private static List<String> withThoseAround(String folder) {
        List<String> names = Arrays.asList(folder.split(HlsFolderName.SEPARATOR));
        return IntStream.rangeClosed(1, names.size())
                .mapToObj(count -> String.join(HlsFolderName.SEPARATOR, names.subList(0, count)))
                .toList();
    }
}
