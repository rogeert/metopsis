package com.metopsis.core;

import java.io.IOException;
import java.nio.file.DirectoryIteratorException;
import java.nio.file.DirectoryStream;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/** Makes the folder of an HLS package ready. Never touches anything that doesn't belong to a package. */
final class HlsFolder {

    private static final Logger LOG = LoggerFactory.getLogger(HlsFolder.class);

    private final Path folder;

    HlsFolder(Path folder) {
        this.folder = folder;
    }

    /** Why a folder can't be used, for people. */
    static final class UnusableException extends Exception {

        private static final long serialVersionUID = 1L;

        UnusableException(String message, Throwable cause) {
            super(message, cause);
        }
    }

    /**
     * Makes the folder and those inside it. An earlier package is deleted if that is allowed.
     *
     * @return what keeps other runs out until it is closed
     * @throws UnusableException if the folder is in use for something else. Then nothing has changed
     */
    HlsFolderLock prepare(HlsPlan plan) throws UnusableException {
        boolean overwrites = plan.settings().overwrites();
        try {
            if (Files.exists(folder, LinkOption.NOFOLLOW_LINKS)) {
                // Before the lock, so that nothing at all changes in a folder that can't be used.
                checkInput(plan.input());
                checkAndListEarlierPackage(overwrites);
            } else {
                Files.createDirectory(folder);
            }
            HlsFolderLock lock = HlsFolderLock.take(folder);
            try {
                fill(plan, overwrites);
                return lock;
            } catch (IOException | UnusableException | RuntimeException e) {
                lock.close();
                throw e;
            }
        } catch (FileAlreadyExistsException e) {
            throw new UnusableException("\"" + e.getFile() + "\" was just made by someone else. Only one run can write"
                    + " to a folder: choose another one for this package.", e);
        } catch (NoSuchFileException e) {
            throw new UnusableException("The folder \"" + folder + "\" can't be made, because the one around it is"
                    + " missing. Make that first.", e);
        } catch (IOException e) {
            throw new UnusableException("The folder \"" + folder + "\" can't be used: " + e
                    + ". Check that this program may write there, and that no other program uses it.", e);
        }
    }

    /** Deletes the package, while the folder is still locked. Nothing at all if there is anything else in it. */
    void deletePackage() {
        try {
            for (Path file : checkAndListEarlierPackage(true)) {
                Files.delete(file);
            }
        } catch (IOException | UnusableException e) {
            LOG.warn("Could not delete the package in {}, which a failed run had begun.", folder, e);
        }
    }

    private void checkInput(Input input) throws IOException, UnusableException {
        Optional<Path> film = input.file();
        if (film.isPresent() && Files.exists(film.get()) && film.get().toRealPath().startsWith(folder.toRealPath())) {
            throw new UnusableException("The input is inside the folder of the package, \"" + folder
                    + "\". Choose another folder.", null);
        }
    }

    /** Looks again, because another run may have ended just before the lock was free. */
    private void fill(HlsPlan plan, boolean overwrites) throws IOException, UnusableException {
        for (Path old : checkAndListEarlierPackage(overwrites)) {
            Files.delete(old);
        }
        for (String name : plan.folders()) {
            Files.createDirectory(folder.resolve(name));
        }
    }

    /**
     * Checks that nothing but an earlier package is in the folder, and lists all of it in the order in which it can be
     * deleted. The lock isn't part of it.
     *
     * @throws UnusableException if there is one that may not be deleted, or if there is anything else
     */
    private List<Path> checkAndListEarlierPackage(boolean overwrites) throws IOException, UnusableException {
        if (!Files.isDirectory(folder)) {
            throw new UnusableException("\"" + folder + "\" is a file, but the package needs a folder.", null);
        }
        List<Path> top = entries(folder).stream().filter(entry -> !isLock(entry)).toList();
        if (!top.isEmpty() && !overwrites) {
            throw new UnusableException("The folder \"" + folder + "\" isn't empty. Choose a new one, or call"
                    + " overwrite() on the package to replace an earlier one.", null);
        }
        List<Path> files = new ArrayList<>();
        List<Path> folders = new ArrayList<>();
        for (Path entry : top) {
            String name = entry.getFileName().toString();
            if (isFile(entry) && HlsLayout.isTopFile(name)) {
                // First, so that a package that is only half deleted doesn't look usable.
                files.addFirst(entry);
            } else if (isFolder(entry) && HlsLayout.isFolder(name)) {
                folders.add(entry);
                for (Path file : entries(entry)) {
                    if (!isFile(file) || !HlsLayout.isFileIn(name, file.getFileName().toString())) {
                        throw notPartOfPackage(file);
                    }
                    files.addLast(file);
                }
            } else {
                throw notPartOfPackage(entry);
            }
        }
        files.addAll(folders);
        return files;
    }

    private static boolean isLock(Path entry) {
        return entry.getFileName().toString().equals(HlsLayout.LOCK);
    }

    private UnusableException notPartOfPackage(Path entry) {
        return new UnusableException("The folder \"" + folder + "\" has something in it that isn't part of an HLS"
                + " package: \"" + folder.relativize(entry) + "\". Nothing was deleted. Move it away, or choose"
                + " another folder.", null);
    }

    private static List<Path> entries(Path folder) throws IOException {
        List<Path> entries = new ArrayList<>();
        try (DirectoryStream<Path> stream = Files.newDirectoryStream(folder)) {
            stream.forEach(entries::add);
        } catch (DirectoryIteratorException e) {
            throw e.getCause();
        }
        return entries;
    }

    /** Not for a link, and not for a junction, which Windows calls a folder that is also something else. */
    private static boolean isFolder(Path path) throws IOException {
        BasicFileAttributes attributes = attributes(path);
        return attributes.isDirectory() && !attributes.isOther();
    }

    private static boolean isFile(Path path) throws IOException {
        return attributes(path).isRegularFile();
    }

    private static BasicFileAttributes attributes(Path path) throws IOException {
        return Files.readAttributes(path, BasicFileAttributes.class, LinkOption.NOFOLLOW_LINKS);
    }
}
