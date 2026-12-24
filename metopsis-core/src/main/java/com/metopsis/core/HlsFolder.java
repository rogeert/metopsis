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
import java.util.Map;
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
                findEarlierPackage(overwrites);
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
            delete(findEarlierPackage(true));
        } catch (IOException | UnusableException e) {
            LOG.warn("Could not delete the package in {}, which a failed run had begun.", folder, e);
        }
    }

    void checkInput(Input input) throws IOException, UnusableException {
        Optional<Path> film = input.file();
        if (film.isPresent() && Files.exists(film.get()) && film.get().toRealPath().startsWith(folder.toRealPath())) {
            throw new UnusableException("The input is inside the folder of the package, \"" + folder
                    + "\". Move it, or choose another folder.", null);
        }
    }

    /**
     * A finished package.
     *
     * @param record all folders that belong to it, also those of a run that ended before the master playlist had them
     */
    record Finished(HlsRecord record, HlsMaster master) {}

    /** @throws UnusableException if there is none, or if it isn't from Metopsis */
    Finished readFinished() throws IOException, UnusableException {
        Path master = folder.resolve(HlsLayout.MASTER);
        if (!Files.exists(master)) {
            throw new UnusableException("There is no finished HLS package in \"" + folder + "\", so nothing can be added."
                    + " Make one first, without addToExisting().", null);
        }
        HlsRecord record = readRecord().orElseThrow(() -> new UnusableException("The package in \"" + folder
                + "\" isn't from Metopsis, so nothing can be added. Make a new one from the film.", null));
        HlsMaster playlist = new HlsMaster(Files.readString(master));
        if (playlist.isEmpty()) {
            throw new UnusableException("The master playlist \"" + master + "\" was changed and lists nothing to play, so"
                    + " nothing can be added. Make the package again.", null);
        }
        return new Finished(record, playlist);
    }

    /** What the segments of a finished package are. Only fragmented MP4 has a start file. */
    HlsSegmentFormat formatOf(HlsRecord record) {
        return record.folders().keySet().stream().anyMatch(name -> has(HlsLayout.address(name, HlsLayout.START_FILE)))
                ? HlsSegmentFormat.FMP4 : HlsSegmentFormat.MPEG_TS;
    }

    /** Whether a finished package has encrypted tracks. */
    boolean isEncrypted(HlsRecord record) throws IOException {
        for (String name : record.folders().keySet()) {
            if (HlsEncryption.isIn(folder.resolve(name))) {
                return true;
            }
        }
        return false;
    }

    boolean has(String name) {
        return Files.exists(folder.resolve(name), LinkOption.NOFOLLOW_LINKS);
    }

    /** Makes the folder for new tracks inside a package that is locked. Deletes what an earlier run left there. */
    void prepareInside(HlsPlan plan) throws IOException, UnusableException {
        Files.createDirectories(folder);
        fill(plan, true);
    }

    /** Checks that a folder has nothing in it that isn't part of its track. */
    void requireOnlyTrack(String name, HlsLayout.Content content) throws IOException, UnusableException {
        list(folder.resolve(name), name, Optional.of(new HlsRecord(Map.of(name, content))), new ArrayList<>());
    }

    /** Looks again, because another run may have ended just before the lock was free. */
    private void fill(HlsPlan plan, boolean overwrites) throws IOException, UnusableException {
        delete(findEarlierPackage(overwrites));
        HlsRecord record = plan.record();
        try {
            // Before the folders, so that they are known even if this program ends in between.
            record.write(folder);
            for (String name : record.folders().keySet()) {
                Path track = folder.resolve(name);
                Files.createDirectories(track.getParent());
                Files.createDirectory(track);
            }
        } catch (IOException e) {
            // Otherwise the next try would find a folder that isn't empty.
            deletePackage();
            throw e;
        }
    }

    /**
     * Checks that nothing but an earlier package is in the folder, and lists all of it in the order in which it can be
     * deleted. The lock isn't part of it.
     *
     * <p>Two things must be true for each file: its folder is one that the package says it has, and its name is one that
     * a package has there.
     *
     * @throws UnusableException if there is one that may not be deleted, or if there is anything else
     */
    private EarlierPackage findEarlierPackage(boolean overwrites) throws IOException, UnusableException {
        if (!Files.isDirectory(folder)) {
            throw new UnusableException("\"" + folder + "\" is a file, but the package needs a folder.", null);
        }
        if (entries(folder).stream().allMatch(this::isLock)) {
            return new EarlierPackage(List.of(), Optional.empty());
        }
        if (!overwrites) {
            throw new UnusableException("The folder \"" + folder + "\" isn't empty. Choose a new one, or call"
                    + " overwrite() on the package to replace an earlier one.", null);
        }
        Optional<HlsRecord> record = readRecord();
        List<Path> files = new ArrayList<>();
        list(folder, "", record, files);
        Path master = folder.resolve(HlsLayout.MASTER);
        if (files.remove(master)) {
            // First, so that a package that is only half deleted doesn't look usable.
            files.addFirst(master);
        }
        files.remove(folder.resolve(HlsLayout.RECORD));
        return new EarlierPackage(files, record);
    }

    /**
     * What may be deleted, in this order.
     *
     * @param files without the list of folders
     * @param record empty if a run ended before it was written
     */
    private record EarlierPackage(List<Path> files, Optional<HlsRecord> record) {}

    /** The list is in a file of its own from the first step to the last, so that a half deleted package is known. */
    private void delete(EarlierPackage old) throws IOException {
        Path list = folder.resolve(HlsLayout.RECORD);
        if (old.record.isPresent() && !Files.exists(list)) {
            old.record.get().write(folder);
        }
        for (Path file : old.files) {
            // The unfinished list may just have been finished.
            Files.deleteIfExists(file);
        }
        Files.deleteIfExists(list);
    }

    /**
     * If there are two lists, the other one must have all folders of the master playlist, and may have more if a run
     * ended while it added tracks. Otherwise the master playlist is from another tool.
     */
    private Optional<HlsRecord> readRecord() throws IOException, UnusableException {
        Path own = folder.resolve(HlsLayout.RECORD);
        Path master = folder.resolve(HlsLayout.MASTER);
        boolean hasOwn = Files.exists(own, LinkOption.NOFOLLOW_LINKS);
        Optional<HlsRecord> record = hasOwn ? readRecord(own) : Optional.empty();
        if (hasOwn && record.isEmpty()) {
            throw damaged(own, null);
        }
        if (!Files.exists(master, LinkOption.NOFOLLOW_LINKS)) {
            return record;
        }
        Optional<HlsRecord> inMaster = readRecord(master);
        if (hasOwn && !inMaster.filter(record.get()::hasAllOf).isPresent()) {
            throw new UnusableException("The folder \"" + folder + "\" has a master playlist, \"" + HlsLayout.MASTER
                    + "\", that doesn't match the list of folders in \"" + HlsLayout.RECORD + "\", so it is probably"
                    + " from another tool. Nothing was deleted. Delete the folder yourself, or choose another.", null);
        }
        return hasOwn ? record : inMaster;
    }

    private Optional<HlsRecord> readRecord(Path file) throws IOException, UnusableException {
        if (!isFile(file)) {
            throw notPartOfPackage(file, true);
        }
        try {
            return HlsRecord.in(file);
        } catch (HlsRecord.DamagedException e) {
            throw damaged(file, e);
        }
    }

    private UnusableException damaged(Path file, Exception cause) {
        return new UnusableException("The list of folders in \"" + file + "\" was changed or is damaged,"
                + " so it isn't certain what belongs to the package. Nothing was deleted. Delete the folder yourself, or"
                + " choose another.", cause);
    }

    /** Adds everything below a folder, and what is in a folder before the folder itself. */
    private void list(Path parent, String name, Optional<HlsRecord> record, List<Path> found)
            throws IOException, UnusableException {
        for (Path entry : entries(parent)) {
            String fileName = entry.getFileName().toString();
            String inside = name.isEmpty() ? fileName : name + HlsFolderName.SEPARATOR + fileName;
            if (isFolder(entry) && inside.equals(HlsLayout.ADDED)) {
                // Itself like a package, left by a run that added tracks and was killed.
                found.addAll(new HlsFolder(entry).findEarlierPackage(true).files);
                found.add(entry.resolve(HlsLayout.RECORD));
            } else if (isFolder(entry) && isKnown(inside, record)) {
                list(entry, inside, record, found);
            } else if (!isFile(entry) || !mayHave(name, fileName, record)) {
                throw notPartOfPackage(entry, record.isPresent());
            }
            if (!isLock(entry)) {
                found.add(entry);
            }
        }
    }

    /** Whether it is the folder of a track, or one around it. */
    private static boolean isKnown(String name, Optional<HlsRecord> record) {
        return contentOf(name, record).isPresent() || record.stream()
                .flatMap(known -> known.folders().keySet().stream())
                .anyMatch(known -> known.startsWith(name + HlsFolderName.SEPARATOR));
    }

    /** @param name of the folder; empty for the one of the package */
    private static boolean mayHave(String name, String file, Optional<HlsRecord> record) {
        // A run writes the list before anything else, so without one only its unfinished form can be there.
        return name.isEmpty() ? record.isPresent() ? HlsLayout.isTopFile(file) : HlsLayout.isBeforeRecord(file)
                : contentOf(name, record).filter(content -> content.mayHave(file)).isPresent();
    }

    private static Optional<HlsLayout.Content> contentOf(String name, Optional<HlsRecord> record) {
        return record.map(known -> known.folders().get(name));
    }

    private boolean isLock(Path entry) {
        return entry.equals(folder.resolve(HlsLayout.LOCK));
    }

    private UnusableException notPartOfPackage(Path entry, boolean hasRecord) {
        return new UnusableException("The folder \"" + folder + "\" has something in it that isn't part of an HLS"
                + " package: \"" + folder.relativize(entry) + "\"."
                + (hasRecord ? "" : " It has no list of folders from Metopsis.")
                + " Nothing was deleted. Move it away, or choose another folder.", null);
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
