package com.metopsis.core;

import java.io.IOException;
import java.nio.channels.FileChannel;
import java.nio.channels.OverlappingFileLockException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.Optional;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Keeps other runs out of the folder of a package, also those of other programs. It is a locked file in the folder. If
 * the program is killed, the system takes back the lock and only the file stays, which locks nobody out.
 */
final class HlsFolderLock implements AutoCloseable {

    private static final Logger LOG = LoggerFactory.getLogger(HlsFolderLock.class);

    private final Path file;
    private final FileChannel channel;

    private HlsFolderLock(Path file, FileChannel channel) {
        this.file = file;
        this.channel = channel;
    }

    /** Locks a folder; empty if another run has it. */
    static Optional<HlsFolderLock> take(Path folder) throws IOException {
        Path file = folder.resolve(HlsLayout.LOCK);
        FileChannel channel = FileChannel.open(file, StandardOpenOption.CREATE, StandardOpenOption.WRITE);
        try {
            // The other run may have deleted the file just after it was opened here. Then this lock would mean nothing.
            if (channel.tryLock() != null && Files.exists(file)) {
                return Optional.of(new HlsFolderLock(file, channel));
            }
        } catch (OverlappingFileLockException e) {
            // Another run of this program.
        } catch (IOException | RuntimeException e) {
            channel.close();
            throw e;
        }
        channel.close();
        return Optional.empty();
    }

    /** Lets others in. Can be called twice. */
    @Override
    public void close() {
        if (!channel.isOpen()) {
            return;
        }
        try (channel) {
            // While it is still locked, so that this never deletes the file of the next run.
            Files.deleteIfExists(file);
        } catch (IOException e) {
            LOG.debug("{} stays. It locks nobody out.", file, e);
        }
    }
}
