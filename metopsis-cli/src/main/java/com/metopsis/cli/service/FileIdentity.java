package com.metopsis.cli.service;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

/**
 * Recognises a file under every spelling and through links, even if it doesn't exist yet.
 *
 * @param path with links resolved as far as the file and its folder exist
 */
record FileIdentity(Path path) {

    /** Whether one of them is the other or lies inside it. */
    boolean overlaps(FileIdentity other) {
        return contains(other) || other.contains(this);
    }

    /** Whether the other one is this, or lies inside this folder. */
    boolean contains(FileIdentity other) {
        return other.path.startsWith(path);
    }

    static FileIdentity of(Path file) {
        try {
            if (Files.exists(file)) {
                return new FileIdentity(file.toRealPath());
            }
            Path folder = file.getParent();
            return new FileIdentity(folder == null ? file : folder.toRealPath().resolve(file.getFileName()));
        } catch (IOException e) {
            // It was deleted meanwhile or can't be read. Its written path is the best there is.
            return new FileIdentity(file.toAbsolutePath().normalize());
        }
    }
}
