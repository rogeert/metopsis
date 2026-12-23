package com.metopsis.cli.menu;

import com.metopsis.cli.protocol.Home;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.util.Optional;

/** Remembers the folder in which the user last picked a file. */
final class LastFolder {

    private static final String FILE = "menu.folder";
    private static final Path CURRENT = Path.of("").toAbsolutePath();

    /** Where systems keep films, in the folder of the user. */
    private static final String[] FILM_FOLDERS = {"Videos", "Movies"};

    private final Path file;

    LastFolder(Home home) {
        this.file = home.folder().resolve(FILE);
    }

    /** The last folder; the first time the current one, or that for films if the current one has none. */
    Folder read() {
        Optional<Path> last = remembered();
        if (last.isPresent()) {
            return Folder.read(last.get());
        }
        Folder current = Folder.read(CURRENT);
        if (current.hasMedia()) {
            return current;
        }
        for (String name : FILM_FOLDERS) {
            Path films = Path.of(System.getProperty("user.home"), name);
            if (Files.isDirectory(films)) {
                return Folder.read(films);
            }
        }
        return current;
    }

    private Optional<Path> remembered() {
        try {
            return Optional.of(Path.of(Files.readString(file).strip())).filter(Files::isDirectory);
        } catch (IOException | InvalidPathException e) {
            return Optional.empty();
        }
    }

    void remember(Path folder) {
        try {
            Files.writeString(file, folder.toString());
        } catch (IOException e) {
            // Only a convenience: the next menu begins elsewhere.
        }
    }
}
