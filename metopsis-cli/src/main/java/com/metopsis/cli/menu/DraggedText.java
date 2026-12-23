package com.metopsis.cli.menu;

import java.io.File;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/** Finds files in text that a terminal writes when files are dragged into its window. */
final class DraggedText {

    /** On Windows it separates folders. Elsewhere terminals put it before spaces and other special characters. */
    private static final boolean HAS_ESCAPES = File.separatorChar != '\\';

    private DraggedText() {}

    /** The files that this text names; empty if it isn't only full paths of files that exist. Asks the disk. */
    static List<Path> filesIn(String text) {
        Optional<Path> whole = existing(text);
        if (whole.isPresent()) {
            return List.of(whole.get());
        }
        List<Path> files = new ArrayList<>();
        for (String name : split(text, HAS_ESCAPES)) {
            Optional<Path> file = existing(name);
            if (file.isEmpty()) {
                return List.of();
            }
            files.add(file.get());
        }
        return files;
    }

    private static Optional<Path> existing(String text) {
        try {
            return Optional.of(Path.of(text)).filter(Path::isAbsolute).filter(Files::exists);
        } catch (InvalidPathException e) {
            return Optional.empty();
        }
    }

    /** The names, without quotes and, if there can be any, without escapes. */
    static List<String> split(String text, boolean hasEscapes) {
        List<String> names = new ArrayList<>();
        StringBuilder name = new StringBuilder();
        char quote = 0;
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            boolean isQuote = c == '"' || c == '\'' && (hasEscapes || name.isEmpty() || quote == c);
            if (hasEscapes && c == '\\' && quote != '\'' && i + 1 < text.length()) {
                i++;
                name.append(text.charAt(i));
            } else if (quote == 0 && isQuote) {
                quote = c;
            } else if (quote != 0 && c == quote) {
                quote = 0;
            } else if (quote == 0 && c == ' ') {
                addTo(names, name);
            } else {
                name.append(c);
            }
        }
        addTo(names, name);
        return names;
    }

    private static void addTo(List<String> names, StringBuilder name) {
        if (!name.isEmpty()) {
            names.add(name.toString());
            name.setLength(0);
        }
    }
}
