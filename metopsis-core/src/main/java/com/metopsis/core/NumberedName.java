package com.metopsis.core;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.FileVisitOption;
import java.nio.file.FileVisitResult;
import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.nio.file.NotDirectoryException;
import java.nio.file.Path;
import java.nio.file.SimpleFileVisitor;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Optional;
import java.util.OptionalLong;
import java.util.SortedMap;
import java.util.TreeMap;
import java.util.regex.Pattern;
import java.util.stream.IntStream;

/**
 * A name in which FFmpeg puts a number for each file, such as {@code s-%03d.png}. The number can be in a folder too, and
 * several times.
 */
final class NumberedName {

    /** What FFmpeg makes of the percent signs that belong to no number. */
    enum PercentSigns {
        /** {@code %%} and {@code %5%} become one. With any other, the name is taken as it is. */
        JOINED,
        /** All stay as they are. */
        KEPT
    }

    private static final Pattern PLACE = Pattern.compile("%(\\d*)([%d])");
    private static final int WIDTH = 1;
    private static final int KIND = 2;
    private static final String PERCENT = "%";

    /** No name is longer, on Windows and on Linux. */
    private static final int LONGEST_NAME = 255;

    /** More don't fit into a {@code long}. */
    private static final int MOST_DIGITS = 18;

    private static final Pattern ZEROS = Pattern.compile("^0+(?=\\d)");

    /** Windows leaves these out at the end of a name. */
    private static final Pattern DROPPED_END = Pattern.compile("[. ]+$");

    private final Path template;
    private final PercentSigns percentSigns;

    /** Which part of the path has the first number. */
    private final int numbered;

    private NumberedName(Path template, PercentSigns percentSigns, int numbered) {
        this.template = template;
        this.percentSigns = percentSigns;
        this.numbered = numbered;
    }

    /** Empty if FFmpeg would take the name as it is. */
    static Optional<NumberedName> of(Path path, PercentSigns percentSigns) {
        boolean isUnderstood = percentSigns == PercentSigns.KEPT
                || !PLACE.matcher(path.toString()).replaceAll("").contains(PERCENT);
        if (!isUnderstood) {
            return Optional.empty();
        }
        return IntStream.range(0, path.getNameCount())
                .filter(index -> firstNumberIn(path.getName(index).toString()) >= 0)
                .mapToObj(index -> new NumberedName(path, percentSigns, index))
                .findFirst();
    }

    private static int firstNumberIn(String text) {
        return PLACE.matcher(text).results()
                .filter(place -> !place.group(KIND).equals(PERCENT))
                .mapToInt(place -> place.start())
                .findFirst()
                .orElse(-1);
    }

    /**
     * The files with this name that exist, from this number on, in their order.
     *
     * @throws UncheckedIOException if the folder can't be listed; the message says which
     */
    List<Path> existingFrom(long first) {
        Path folder = template.getRoot() == null ? Path.of("") : template.getRoot();
        for (int i = 0; i < numbered; i++) {
            folder = folder.resolve(filled(template.getName(i).toString(), first));
        }
        Search search = new Search(folder, first);
        try {
            // This also gives the kind of each file, which would take long to ask for one by one.
            Files.walkFileTree(folder, EnumSet.of(FileVisitOption.FOLLOW_LINKS), 1, search);
        } catch (NoSuchFileException | NotDirectoryException e) {
            return List.of();
        } catch (IOException e) {
            throw new UncheckedIOException(
                    "Metopsis can't see which files exist in " + folder.toAbsolutePath(), e);
        }
        return List.copyOf(search.found.values());
    }

    private final class Search extends SimpleFileVisitor<Path> {

        private final Path folder;
        private final long first;
        private final String name = template.getName(numbered).toString();
        private final boolean isInFolder = numbered < template.getNameCount() - 1;
        private final int start;
        private final SortedMap<Long, Path> found = new TreeMap<>();

        Search(Path folder, long first) {
            this.folder = folder;
            this.first = first;
            this.start = filled(name.substring(0, firstNumberIn(name)), first).length();
        }

        @Override
        public FileVisitResult visitFile(Path entry, BasicFileAttributes attributes) {
            String entryName = entry.getFileName().toString();
            for (long number : numbersIn(entryName)) {
                Path file = Path.of(filled(template.toString(), number));
                boolean isThisEntry = !isInFolder && filled(name, number).equals(entryName);
                // Otherwise the file system decides, for example whether capital letters matter.
                if (isThisEntry ? attributes.isRegularFile() : Files.isRegularFile(file)) {
                    found.put(number, file);
                }
            }
            return FileVisitResult.CONTINUE;
        }

        @Override
        public FileVisitResult visitFileFailed(Path entry, IOException problem) throws IOException {
            if (entry.equals(folder)) {
                throw problem;
            }
            return FileVisitResult.CONTINUE;
        }

        /** Tries every beginning of the digits, because others can follow the number, as in {@code %d5.png}. */
        private List<Long> numbersIn(String entryName) {
            List<Long> numbers = new ArrayList<>();
            for (int end = start + 1; end <= entryName.length() && isDigit(entryName.charAt(end - 1)); end++) {
                OptionalLong number = numberIn(entryName.substring(start, end));
                if (number.isEmpty()) {
                    break;
                }
                if (number.getAsLong() >= first && isSame(filled(name, number.getAsLong()), entryName)) {
                    numbers.add(number.getAsLong());
                }
            }
            return numbers;
        }
    }

    private static boolean isDigit(char character) {
        return character >= '0' && character <= '9';
    }

    private static OptionalLong numberIn(String digits) {
        String withoutZeros = ZEROS.matcher(digits).replaceFirst("");
        return withoutZeros.length() > MOST_DIGITS
                ? OptionalLong.empty() : OptionalLong.of(Long.parseLong(withoutZeros));
    }

    /** Whether some file system could take the names for the same one. */
    private static boolean isSame(String name, String other) {
        return name.equalsIgnoreCase(other)
                || DROPPED_END.matcher(name).replaceFirst("").equalsIgnoreCase(other);
    }

    private String filled(String text, long number) {
        return PLACE.matcher(text).replaceAll(place -> {
            if (!place.group(KIND).equals(PERCENT)) {
                return withZeros(number, widthOf(place.group(WIDTH)));
            }
            return percentSigns == PercentSigns.KEPT ? place.group() : PERCENT;
        });
    }

    private static int widthOf(String digits) {
        OptionalLong width = digits.isEmpty() ? OptionalLong.of(0) : numberIn(digits);
        return (int) Math.min(width.orElse(LONGEST_NAME), LONGEST_NAME);
    }

    private static String withZeros(long number, int width) {
        String digits = Long.toString(number);
        return "0".repeat(Math.max(0, width - digits.length())) + digits;
    }
}
