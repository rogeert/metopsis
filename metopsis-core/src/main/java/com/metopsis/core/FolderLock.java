package com.metopsis.core;

import java.io.IOException;
import java.io.RandomAccessFile;
import java.nio.channels.OverlappingFileLockException;
import java.nio.charset.StandardCharsets;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.nio.file.attribute.BasicFileAttributes;
import java.time.Instant;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Keeps other runs out of a folder that a run fills, also those of other programs. It is a locked file in the folder
 * that names the FFmpeg that writes there.
 *
 * <p>If the program is killed, the system takes back the lock, but its FFmpeg can go on for a while. The file stays,
 * and whoever comes next looks whether that FFmpeg still runs.
 */
final class FolderLock implements AutoCloseable {

    private static final Logger LOG = LoggerFactory.getLogger(FolderLock.class);

    /** The locked file. */
    static final String NAME = "metopsis.lock";

    private static final String READ_AND_WRITE = "rw";

    /** The ID of a process and when it started, because IDs are used again. */
    private static final Pattern WRITER = Pattern.compile("(\\d{1,18}) (\\S+)");
    private static final int LONGEST_WRITER = 100;

    /**
     * The folders that this program has locked. The only state that everything shares, because the lock is like that
     * too: on Linux and macOS it belongs to the program, which loses it as soon as it closes the file anywhere. So a
     * second run may not even open it. A second copy of this class, from another class loader, doesn't see these.
     */
    private static final Set<Object> HELD = ConcurrentHashMap.newKeySet();

    private final Path path;

    /** The folder as it is in {@link #HELD}. */
    private final Object held;

    /** Not used through its channel, which an interrupt would close, and the lock would be gone. */
    private final RandomAccessFile file;

    private final AtomicBoolean isClosed = new AtomicBoolean();

    private FolderLock(Path path, Object held, RandomAccessFile file) {
        this.path = path;
        this.held = held;
        this.file = file;
    }

    /**
     * Locks a folder.
     *
     * @throws UnusableFolderException if another run writes there
     */
    static FolderLock take(Path folder) throws IOException, UnusableFolderException {
        // The same folder can have several paths, also real ones. On Windows there are no keys.
        Path real = folder.toRealPath();
        Object held = keyOf(real).orElse(real);
        if (!HELD.add(held)) {
            throw inUse(folder);
        }
        try {
            return lock(folder, held);
        } catch (IOException | UnusableFolderException | RuntimeException e) {
            HELD.remove(held);
            throw e;
        }
    }

    private static FolderLock lock(Path folder, Object held) throws IOException, UnusableFolderException {
        Path path = folder.resolve(NAME);
        try {
            Files.createFile(path);
        } catch (FileAlreadyExistsException e) {
            // Of another run, or left by one that was killed.
        }
        Optional<Object> before = keyOf(path);
        RandomAccessFile file = new RandomAccessFile(path.toFile(), READ_AND_WRITE);
        try {
            // Another program may have deleted the file, and a third one made a new one, just after it was opened here.
            // Then this lock would mean nothing. On Windows there are no keys, but no open file can be deleted either.
            if (!isLocked(file) || !Files.exists(path) || !keyOf(path).equals(before)) {
                throw inUse(folder);
            }
            Optional<ProcessHandle> writer = writerIn(file);
            if (writer.isPresent()) {
                throw new UnusableFolderException("The program that made the folder \"" + folder + "\" was ended,"
                        + " but its FFmpeg is still writing there: process " + writer.get().pid()
                        + ". Wait until it is done, or choose another folder.", null);
            }
            return new FolderLock(path, held, file);
        } catch (IOException | UnusableFolderException | RuntimeException e) {
            file.close();
            throw e;
        }
    }

    private static UnusableFolderException inUse(Path folder) {
        return new UnusableFolderException("Another run is writing to the folder \"" + folder
                + "\". Wait for it, or choose another folder.", null);
    }

    /** What tells a file from a later one with the same name; empty on Windows, or if there is none. */
    private static Optional<Object> keyOf(Path path) throws IOException {
        try {
            return Optional.ofNullable(Files.readAttributes(path, BasicFileAttributes.class).fileKey());
        } catch (NoSuchFileException e) {
            return Optional.empty();
        }
    }

    private static boolean isLocked(RandomAccessFile file) throws IOException {
        try {
            return file.getChannel().tryLock() != null;
        } catch (OverlappingFileLockException e) {
            // Another run of this program has it.
            return false;
        }
    }

    /** The FFmpeg of an earlier run, if it still runs. Only looks. */
    private static Optional<ProcessHandle> writerIn(RandomAccessFile file) throws IOException {
        byte[] bytes = new byte[LONGEST_WRITER];
        int length = Math.max(0, file.read(bytes));
        Matcher writer = WRITER.matcher(new String(bytes, 0, length, StandardCharsets.UTF_8));
        return writer.matches()
                ? ProcessHandle.of(Long.parseLong(writer.group(1)))
                        .filter(ProcessHandle::isAlive)
                        .filter(process -> startOf(process).filter(writer.group(2)::equals).isPresent())
                : Optional.empty();
    }

    private static Optional<String> startOf(ProcessHandle process) {
        return process.info().startInstant().map(Instant::toString);
    }

    /** Notes which FFmpeg writes to the folder. */
    void isWrittenBy(ProcessHandle process) {
        startOf(process).ifPresent(start -> {
            try {
                file.setLength(0);
                file.seek(0);
                file.write((process.pid() + " " + start).getBytes(StandardCharsets.UTF_8));
            } catch (IOException e) {
                // It has ended already, or the disk is full, which FFmpeg will report.
                LOG.debug("Could not note process {} in {}.", process.pid(), path, e);
            }
        });
    }

    /**
     * Lets others in. Can be called twice.
     *
     * <p>The file of the next run must not be deleted. Where an open file can be deleted, that happens while it is
     * still locked. Windows refuses that, so there it happens afterwards, and would be refused if the next run had
     * opened it.
     */
    @Override
    public void close() {
        if (isClosed.getAndSet(true)) {
            return;
        }
        boolean isDeleted = isDeleted();
        try {
            file.close();
        } catch (IOException e) {
            LOG.debug("Could not close {}.", path, e);
        }
        if (!isDeleted && !isDeleted()) {
            LOG.debug("{} stays, but locks nobody out.", path);
        }
        HELD.remove(held);
    }

    private boolean isDeleted() {
        try {
            Files.deleteIfExists(path);
            return true;
        } catch (IOException e) {
            return false;
        }
    }
}
