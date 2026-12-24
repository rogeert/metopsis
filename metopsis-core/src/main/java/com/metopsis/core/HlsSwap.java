package com.metopsis.core;

import java.io.IOException;
import java.nio.file.DirectoryNotEmptyException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.HashMap;
import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Moves finished tracks to their places in a package. Nothing is written or deleted while it changes, only renamed, and
 * if one step fails, those before it are undone.
 */
final class HlsSwap {

    private static final Logger LOG = LoggerFactory.getLogger(HlsSwap.class);

    /** Where replaced tracks wait in the folder for new ones, until everything is in its place. */
    private static final String REPLACED = "replaced-";

    private final Path folder;
    private final HlsPlan plan;
    private final Deque<Move> done = new ArrayDeque<>();

    private record Move(Path from, Path to) {

        void run() throws IOException {
            Files.move(from, to, StandardCopyOption.ATOMIC_MOVE);
        }

        void undo() throws IOException {
            Files.move(to, from, StandardCopyOption.ATOMIC_MOVE);
        }
    }

    /**
     * Prepares the swap.
     *
     * @param folder of the package
     * @param plan of the new tracks, in their own folder
     */
    HlsSwap(Path folder, HlsPlan plan) {
        this.folder = folder;
        this.plan = plan;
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
        } catch (IOException e) {
            undo(added);
            Files.deleteIfExists(folder.resolve(HlsLayout.UNFINISHED_MASTER));
            if (hadRecord) {
                before.write(folder);
            } else {
                Files.deleteIfExists(folder.resolve(HlsLayout.RECORD));
            }
            throw e;
        }
    }

    /** They are known to the list of the folder that they are in, so that they are deleted with it. */
    private Map<String, Path> placesForReplaced(HlsFolder existing, Map<String, HlsLayout.Content> added)
            throws IOException, HlsFolder.UnusableException {
        Map<String, Path> places = new HashMap<>();
        Map<String, HlsLayout.Content> known = new HashMap<>(plan.record().folders());
        for (Map.Entry<String, HlsLayout.Content> track : added.entrySet()) {
            if (existing.has(track.getKey())) {
                existing.requireOnlyTrack(track.getKey(), track.getValue());
                int number = 1;
                while (known.putIfAbsent(REPLACED + number, track.getValue()) != null) {
                    number++;
                }
                places.put(track.getKey(), plan.folder().resolve(REPLACED + number));
            }
        }
        new HlsRecord(known).write(plan.folder());
        return places;
    }

    private void move(Path from, Path to) throws IOException {
        Move move = new Move(from, to);
        move.run();
        done.push(move);
    }

    private void undo(Map<String, HlsLayout.Content> added) {
        while (!done.isEmpty()) {
            Move move = done.pop();
            try {
                move.undo();
            } catch (IOException e) {
                LOG.warn("Could not move {} back to {}.", move.to, move.from, e);
            }
        }
        added.keySet().forEach(name -> deleteEmpty(folder.resolve(name).getParent()));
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
