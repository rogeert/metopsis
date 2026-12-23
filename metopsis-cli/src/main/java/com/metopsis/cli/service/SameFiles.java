package com.metopsis.cli.service;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.Collection;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.stream.Collectors;

/** Recognises two names of one file on the disk (hard links), which their paths don't tell. */
final class SameFiles {

    private static final Duration PATIENCE = Duration.ofSeconds(2);

    private SameFiles() {}

    /**
     * Whether an existing file is one of the others under another name. Two names of one file are always on the same
     * disk, and that of the file has just answered. So a disk that stays silent is another one and can't have it.
     */
    static boolean isAnyOf(Collection<FileIdentity> others, Path file) {
        Path disk = FileIdentity.of(file).path().getRoot();
        boolean isOnSameDisk = others.stream()
                .map(FileIdentity::path)
                .filter(other -> Objects.equals(other.getRoot(), disk))
                .anyMatch(other -> isSame(other, file));
        return isOnSameDisk || isBehindOtherRoot(others, file, disk);
    }

    /** One disk can have several roots, such as a drive letter for a network folder. */
    private static boolean isBehindOtherRoot(Collection<FileIdentity> others, Path file, Path disk) {
        List<FutureTask<Boolean>> tasks = others.stream()
                .map(FileIdentity::path)
                .filter(other -> !Objects.equals(other.getRoot(), disk))
                .collect(Collectors.groupingBy(other -> String.valueOf(other.getRoot())))
                .values().stream()
                .map(files -> new FutureTask<>(() -> files.stream().anyMatch(other -> isSame(other, file))))
                .toList();
        tasks.forEach(task -> Thread.ofPlatform().daemon().name("same-files").start(task));
        long end = System.nanoTime() + PATIENCE.toNanos();
        return tasks.stream().anyMatch(task -> answerOf(task, end - System.nanoTime()));
    }

    private static boolean answerOf(FutureTask<Boolean> task, long nanos) {
        try {
            return task.get(Math.max(0, nanos), TimeUnit.NANOSECONDS);
        } catch (TimeoutException e) {
            return false;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return true;
        } catch (ExecutionException e) {
            throw new IllegalStateException(e.getCause());
        }
    }

    private static boolean isSame(Path one, Path other) {
        try {
            return Files.isSameFile(one, other);
        } catch (IOException e) {
            // One of them doesn't exist, so replacing the other can't harm it.
            return false;
        }
    }
}
