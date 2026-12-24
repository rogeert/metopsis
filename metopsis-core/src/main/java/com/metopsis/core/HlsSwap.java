package com.metopsis.core;

import java.io.IOException;
import java.nio.file.DirectoryNotEmptyException;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Collectors;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Moves finished tracks to their places in a package. Nothing is written or deleted while it changes, only renamed, and
 * if one step fails, those before it are undone.
 */
final class HlsSwap {

    private static final Logger LOG = LoggerFactory.getLogger(HlsSwap.class);

    /**
     * Where replaced tracks wait in the folder for new ones, until everything is in its place. The number is that of the
     * new track in the list of that folder, from 1 on, so that a later run can tell where the old one belongs.
     */
    private static final String REPLACED = HlsLayout.PRIVATE_NAMES + "replaced-";

    private final Path folder;
    private final HlsPlan plan;
    private final Renaming renaming;
    private final Deque<Move> done = new ArrayDeque<>();

    /** The package is neither as before nor complete. The message says which folders are in the wrong place. */
    static final class NotUndoneException extends IOException {

        private static final long serialVersionUID = 1L;

        NotUndoneException(String message, Throwable cause) {
            super(message, cause);
        }
    }

    /** So that tests can let a step fail. */
    interface Renaming {

        void rename(Path from, Path to) throws IOException;
    }

    private record Move(Path from, Path to) {}

    /**
     * Prepares the swap.
     *
     * @param folder of the package
     * @param plan of the new tracks, in their own folder
     * @param renaming usually {@link #rename}
     */
    HlsSwap(Path folder, HlsPlan plan, Renaming renaming) {
        this.folder = folder;
        this.plan = plan;
        this.renaming = renaming;
    }

    static void rename(Path from, Path to) throws IOException {
        Files.move(from, to, StandardCopyOption.ATOMIC_MOVE);
    }

    /**
     * Puts replaced tracks back if a run ended in the middle of a swap: it was killed, or could not undo it. The
     * unfinished master playlist tells: it gets its name in the last step. Must come before anything else in a run,
     * because that would delete them.
     *
     * @param folder of the package, which is locked
     * @throws HlsFolder.UnusableException if a track can't be put back. Then nothing is lost, and the next run tries again
     */
    static void recover(Path folder) throws IOException, HlsFolder.UnusableException {
        Path unfinished = folder.resolve(HlsLayout.UNFINISHED_MASTER);
        Path newTracks = folder.resolve(HlsLayout.ADDED);
        if (!Files.exists(unfinished) || !Files.isDirectory(newTracks)) {
            return;
        }
        Optional<HlsRecord> record = new HlsFolder(newTracks).readRecord();
        List<String> names = record.map(known -> List.copyOf(known.folders().keySet())).orElse(List.of());
        for (int i = 0; i < names.size(); i++) {
            Path old = newTracks.resolve(REPLACED + (i + 1));
            Path place = folder.resolve(names.get(i));
            if (!Files.exists(old)) {
                continue;
            }
            try {
                if (Files.exists(place)) {
                    rename(place, newTracks.resolve(names.get(i)));
                }
                Files.createDirectories(place.getParent());
                rename(old, place);
            } catch (IOException e) {
                throw new HlsFolder.UnusableException("An earlier run ended while it replaced \"" + place + "\", and the"
                        + " old track can't be put back from \"" + old + "\": " + e + "\nClose the programs that use the"
                        + " folder, and run it again.", e);
            }
            LOG.info("Put {} back, which an earlier run had not finished replacing.", place);
        }
        try (DirectoryStream<Path> lost = Files.newDirectoryStream(newTracks, REPLACED + "*")) {
            for (Path old : lost) {
                throw new HlsFolder.UnusableException("An earlier run ended while it replaced tracks, and nothing tells"
                        + " where \"" + old + "\" belongs. Compare it with the folders in \"" + HlsLayout.MASTER
                        + "\", and move it to the one that is missing, or in place of the"
                        + " new one.", null);
            }
        }
        Files.delete(unfinished);
    }

    /**
     * Changes the package.
     *
     * @param before the folders of the package until now
     * @param after its folders with the new ones
     * @param added the folders to move
     * @param master the new master playlist
     * @throws IOException if it failed. Then the package is as before
     */
    void run(HlsRecord before, HlsRecord after, Map<String, HlsLayout.Content> added, String master)
            throws IOException, HlsFolder.UnusableException {
        HlsFolder existing = new HlsFolder(folder);
        boolean hadRecord = existing.has(HlsLayout.RECORD);
        Map<String, Path> replaced = placesForReplaced(existing, added);
        try {
            Files.writeString(folder.resolve(HlsLayout.UNFINISHED_MASTER), master);
            // So that the new folders are known even if this program ends in between.
            after.write(folder);
            for (String name : added.keySet()) {
                Path target = folder.resolve(name);
                if (replaced.containsKey(name)) {
                    move(target, replaced.get(name));
                } else {
                    Files.createDirectories(target.getParent());
                }
                move(plan.folder().resolve(name), target);
            }
            HlsPlaylists.publishMaster(folder);
        } catch (IOException | RuntimeException e) {
            // If that fails, the unfinished master playlist stays, as a sign for the next run.
            undo(added, e);
            try {
                Files.deleteIfExists(folder.resolve(HlsLayout.UNFINISHED_MASTER));
                if (hadRecord) {
                    before.write(folder);
                } else {
                    Files.deleteIfExists(folder.resolve(HlsLayout.RECORD));
                }
            } catch (IOException another) {
                // A longer list of folders does no harm.
                e.addSuppressed(another);
            }
            throw e;
        }
    }

    /** They are known to the list of the folder that they are in, so that they are deleted with it. */
    private Map<String, Path> placesForReplaced(HlsFolder existing, Map<String, HlsLayout.Content> added)
            throws IOException, HlsFolder.UnusableException {
        Map<String, Path> places = new HashMap<>();
        List<String> names = List.copyOf(plan.record().folders().keySet());
        Map<String, HlsLayout.Content> known = new LinkedHashMap<>(plan.record().folders());
        for (Map.Entry<String, HlsLayout.Content> track : added.entrySet()) {
            if (existing.has(track.getKey())) {
                existing.requireOnlyTrack(track.getKey(), track.getValue());
                String place = REPLACED + (names.indexOf(track.getKey()) + 1);
                known.put(place, track.getValue());
                places.put(track.getKey(), plan.folder().resolve(place));
            }
        }
        new HlsRecord(known).write(plan.folder());
        return places;
    }

    private void move(Path from, Path to) throws IOException {
        renaming.rename(from, to);
        done.push(new Move(from, to));
    }

    /** @throws NotUndoneException if a folder can't go back. The others still do */
    private void undo(Map<String, HlsLayout.Content> added, Exception cause) throws NotUndoneException {
        List<Move> lost = new ArrayList<>();
        while (!done.isEmpty()) {
            Move move = done.pop();
            try {
                renaming.rename(move.to, move.from);
            } catch (IOException e) {
                cause.addSuppressed(e);
                lost.add(move);
            }
        }
        added.keySet().forEach(name -> deleteEmpty(folder.resolve(name).getParent()));
        if (!lost.isEmpty()) {
            throw new NotUndoneException(lost.stream()
                    .map(move -> "\"" + move.to + "\" should be \"" + move.from + "\"")
                    .collect(Collectors.joining(", ")), cause);
        }
    }

    /** The folders that were made for a new track. */
    private void deleteEmpty(Path around) {
        try {
            for (Path path = around; !path.equals(folder); path = path.getParent()) {
                Files.deleteIfExists(path);
            }
        } catch (DirectoryNotEmptyException e) {
            // Another track is in there.
        } catch (IOException e) {
            LOG.debug("{} stays.", around, e);
        }
    }
}
