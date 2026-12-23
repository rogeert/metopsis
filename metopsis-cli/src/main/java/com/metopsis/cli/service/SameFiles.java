package com.metopsis.cli.service;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.BasicFileAttributes;
import java.time.Duration;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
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
     * The first of these existing files that is one of the others under another name.
     *
     * <p>Two names of one file are always on the same disk, and those of the files have just answered. So a disk that
     * stays silent is another one and can't have it.
     */
    static Optional<Path> anyOf(Collection<FileIdentity> others, List<Path> files) {
        // There can be many files, so each one is only looked at once.
        Map<Object, List<Path>> byMark = files.stream()
                .flatMap(file -> markOf(file).stream().map(mark -> Map.entry(mark, file)))
                .collect(Collectors.groupingBy(
                        entry -> entry.getKey(), Collectors.mapping(entry -> entry.getValue(), Collectors.toList())));
        Set<Path> disks = files.stream()
                .map(file -> file.toAbsolutePath().getParent())
                .distinct()
                .map(folder -> FileIdentity.of(folder).path().getRoot())
                .collect(Collectors.toSet());
        Map<Boolean, List<Path>> onTheseDisks = others.stream()
                .map(FileIdentity::path)
                .collect(Collectors.partitioningBy(other -> disks.contains(other.getRoot())));
        return firstSame(onTheseDisks.get(true), byMark)
                .or(() -> behindOtherRoots(onTheseDisks.get(false), byMark, files));
    }

    /** One disk can have several roots, such as a drive letter for a network folder. */
    private static Optional<Path> behindOtherRoots(
            List<Path> others, Map<Object, List<Path>> byMark, List<Path> files) {
        List<FutureTask<Optional<Path>>> tasks = others.stream()
                .collect(Collectors.groupingBy(other -> String.valueOf(other.getRoot())))
                .values().stream()
                .map(onOneRoot -> new FutureTask<>(() -> firstSame(onOneRoot, byMark)))
                .toList();
        tasks.forEach(task -> Thread.ofPlatform().daemon().name("same-files").start(task));
        long end = System.nanoTime() + PATIENCE.toNanos();
        return tasks.stream()
                .flatMap(task -> answerOf(task, end - System.nanoTime(), files.getFirst()).stream())
                .findFirst();
    }

    /** @param ifInterrupted the answer then, so that nothing is replaced without a check */
    private static Optional<Path> answerOf(FutureTask<Optional<Path>> task, long nanos, Path ifInterrupted) {
        try {
            return task.get(Math.max(0, nanos), TimeUnit.NANOSECONDS);
        } catch (TimeoutException e) {
            return Optional.empty();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return Optional.of(ifInterrupted);
        } catch (ExecutionException e) {
            throw new IllegalStateException(e.getCause());
        }
    }

    private static Optional<Path> firstSame(List<Path> others, Map<Object, List<Path>> byMark) {
        return others.stream()
                .flatMap(other -> markOf(other).stream()
                        .flatMap(mark -> byMark.getOrDefault(mark, List.of()).stream())
                        .filter(file -> isSame(other, file)))
                .findFirst();
    }

    /**
     * What all names of one file have in common, and most other files don't. Empty if there is no such file: then
     * replacing the other one can't harm it.
     */
    private static Optional<Object> markOf(Path file) {
        try {
            BasicFileAttributes found = Files.readAttributes(file, BasicFileAttributes.class);
            // Windows has no key.
            return Optional.of(Objects.requireNonNullElse(found.fileKey(), found.creationTime()));
        } catch (IOException e) {
            return Optional.empty();
        }
    }

    private static boolean isSame(Path one, Path other) {
        try {
            return Files.isSameFile(one, other);
        } catch (IOException e) {
            return false;
        }
    }
}
