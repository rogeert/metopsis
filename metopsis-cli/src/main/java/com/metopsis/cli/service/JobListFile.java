package com.metopsis.cli.service;

import com.metopsis.cli.protocol.DamagedMessageException;
import com.metopsis.cli.protocol.PrivateFolder;
import com.metopsis.cli.protocol.RecordCodec;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.file.AccessDeniedException;
import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.time.DateTimeException;
import java.util.Optional;
import java.util.Set;
import java.util.zip.CRC32;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * The file with the list of jobs. It is always complete: a new one is written beside it and then takes its place.
 *
 * <p>It starts with a mark, the version, the length and a checksum of the list. Only the holder of the lock of the
 * service may use it.
 */
final class JobListFile {

    private static final Logger LOG = LoggerFactory.getLogger(JobListFile.class);

    /** "MTPJ". */
    private static final int MARK = 0x4D54504A;
    private static final int FIRST_VERSION = 1;
    private static final int VERSION = 2;
    private static final int MARK_AND_VERSION_BYTES = 2 * Integer.BYTES;

    private static final String NEW_ENDING = ".new";
    private static final String DAMAGED_NAME = "jobs-damaged.dat";

    /** On Windows, a program that looks at the file, such as a virus scanner, can be in the way for a moment. */
    private static final int ATTEMPTS = 20;
    private static final long PAUSE_MILLIS = 50;

    private final Path file;
    private final Path newFile;

    JobListFile(Path file) {
        this.file = file;
        this.newFile = file.resolveSibling(file.getFileName() + NEW_ENDING);
    }

    /**
     * What was found.
     *
     * @param damagedCopy where a damaged file was put; then the list is empty
     */
    record Loaded(SavedList list, Optional<Path> damagedCopy) {}

    /** The file is from a newer version. It isn't touched, because that version still needs it. */
    static final class NewerVersionException extends Exception {

        private static final long serialVersionUID = 1L;

        NewerVersionException(int version) {
            super("The list of jobs has version " + version + ", but this Metopsis only knows " + VERSION + ".");
        }
    }

    /**
     * Reads the list. A damaged file is put aside.
     *
     * @throws IOException if the file can't be read, or is damaged and can't be put aside
     */
    Loaded load() throws IOException, NewerVersionException {
        byte[] bytes;
        try {
            bytes = Files.readAllBytes(file);
        } catch (NoSuchFileException e) {
            // Not asked before, because that also says no if the system can't tell.
            return new Loaded(SavedList.EMPTY, Optional.empty());
        }
        try {
            return new Loaded(listIn(bytes), Optional.empty());
        } catch (DamagedMessageException e) {
            Path copy = NumberedNames.firstFree(file.resolveSibling(DAMAGED_NAME), Files::exists);
            Files.move(file, copy);
            LOG.warn("The list of jobs was damaged and is now {}.", copy, e);
            return new Loaded(SavedList.EMPTY, Optional.of(copy));
        }
    }

    private static SavedList listIn(byte[] bytes) throws IOException, NewerVersionException {
        DataInputStream in = new DataInputStream(new ByteArrayInputStream(bytes));
        if (bytes.length < MARK_AND_VERSION_BYTES || in.readInt() != MARK) {
            throw new DamagedMessageException("another beginning than a list of jobs");
        }
        int version = in.readInt();
        if (version > VERSION) {
            throw new NewerVersionException(version);
        }
        if (version < FIRST_VERSION
                || in.available() < Integer.BYTES + Long.BYTES
                || in.readInt() != in.available() - Long.BYTES) {
            throw new DamagedMessageException("a version or a length that can't be right");
        }
        long checksum = in.readLong();
        if (checksum != checksumOf(ByteBuffer.wrap(bytes, bytes.length - in.available(), in.available()))) {
            throw new DamagedMessageException("another checksum");
        }
        try {
            return version == FIRST_VERSION
                    ? ((SavedListV1) RecordCodec.read(in, SavedListV1.class)).toPresent()
                    : (SavedList) RecordCodec.read(in, SavedList.class);
        } catch (DateTimeException | ArithmeticException e) {
            throw new DamagedMessageException("a time that can't be right", e);
        }
    }

    private static long checksumOf(ByteBuffer bytes) {
        CRC32 checksum = new CRC32();
        checksum.update(bytes);
        return checksum.getValue();
    }

    /** Replaces the list. If that fails, the old one stays as it is. */
    void save(SavedList list) throws IOException {
        ByteArrayOutputStream content = new ByteArrayOutputStream();
        RecordCodec.write(new DataOutputStream(content), SavedList.class, list);
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        DataOutputStream out = new DataOutputStream(bytes);
        out.writeInt(MARK);
        out.writeInt(VERSION);
        out.writeInt(content.size());
        out.writeLong(checksumOf(ByteBuffer.wrap(content.toByteArray())));
        content.writeTo(out);
        // One that a crash left can have other permissions.
        Files.deleteIfExists(newFile);
        try (FileChannel channel = FileChannel.open(
                newFile, Set.of(StandardOpenOption.CREATE_NEW, StandardOpenOption.WRITE),
                PrivateFolder.forNewFileIn(newFile.getParent()))) {
            ByteBuffer buffer = ByteBuffer.wrap(bytes.toByteArray());
            while (buffer.hasRemaining()) {
                channel.write(buffer);
            }
            channel.force(true);
        }
        replaceOld();
    }

    private void replaceOld() throws IOException {
        for (int attempt = 1; ; attempt++) {
            try {
                Files.move(newFile, file, StandardCopyOption.ATOMIC_MOVE);
                break;
            } catch (AccessDeniedException e) {
                if (attempt == ATTEMPTS || !pause()) {
                    throw e;
                }
            }
        }
        if (!OperatingSystem.isWindows()) {
            // Otherwise a power cut could bring back the old list. Windows can't open folders.
            try (FileChannel folder = FileChannel.open(file.getParent())) {
                folder.force(true);
            }
        }
    }

    /** False if interrupted; the interrupt is kept. */
    private static boolean pause() {
        try {
            Thread.sleep(PAUSE_MILLIS);
            return true;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return false;
        }
    }
}
