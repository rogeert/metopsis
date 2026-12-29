package com.metopsis.core;

import com.metopsis.core.RunResult.Ending;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.BooleanSupplier;
import java.util.stream.Collectors;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Adds tracks to a finished package. FFmpeg writes them into a folder of their own inside the package, and only when
 * they are complete, they move to their places. So the package can be played all the time, and stays as it was if
 * anything goes wrong before that.
 */
final class HlsAddition implements HlsCompletion {

    private static final Logger LOG = LoggerFactory.getLogger(HlsAddition.class);

    private static final String OTHER_FOLDER =
            " Or choose another folder with audioFolders(...) or subtitleFolders(...).";

    /** Of the package. */
    private final Path folder;

    /** Of the new tracks alone, in their own folder. */
    private final HlsPlan plan;

    private final HlsFolderLock lock;
    private final HlsSwap.Renaming renaming;

    /** Whether a track of the package could not go back to its place. */
    private boolean hasLostTrack;

    private HlsAddition(Path folder, HlsPlan plan, HlsFolderLock lock, HlsSwap.Renaming renaming) {
        this.folder = folder;
        this.plan = plan;
        this.lock = lock;
        this.renaming = renaming;
    }

    @Override
    public HlsFolderLock lock() {
        return lock;
    }

    /**
     * Makes everything ready for FFmpeg.
     *
     * @throws HlsFolder.UnusableException if there is no package, or if the tracks can't be added. Then nothing changed
     */
    static HlsAddition prepare(HlsPlan plan) throws HlsFolder.UnusableException {
        return prepare(plan, HlsSwap::rename);
    }

    static HlsAddition prepare(HlsPlan plan, HlsSwap.Renaming renaming) throws HlsFolder.UnusableException {
        Path folder = plan.folder().getParent();
        HlsFolder existing = new HlsFolder(folder);
        try {
            existing.readFinished();
            existing.checkInput(plan.input());
            HlsFolderLock lock = HlsFolderLock.take(folder);
            try {
                HlsSwap.recover(folder);
                checkFolders(existing, plan);
                new HlsFolder(plan.folder()).prepareInside(plan);
                return new HlsAddition(folder, plan, lock, renaming);
            } catch (IOException | HlsFolder.UnusableException | RuntimeException e) {
                lock.close();
                throw e;
            }
        } catch (IOException e) {
            throw new HlsFolder.UnusableException("The package in \"" + folder + "\" can't be changed: " + e
                    + ". Check that this program may write there, and that no other program uses it.", e);
        }
    }

    private static void checkFolders(HlsFolder existing, HlsPlan plan) throws IOException, HlsFolder.UnusableException {
        HlsFolder.Finished finished = existing.readFinished();
        HlsSegmentFormat format = existing.formatOf(finished.record());
        if (!plan.audio().isEmpty() && format != plan.settings().format()) {
            throw new HlsFolder.UnusableException("The segments of the package are " + format + ", but the new ones would be "
                    + plan.settings().format() + ". Call segmentFormat(HlsSegmentFormat." + format + ").", null);
        }
        if (!plan.audio().isEmpty() && plan.settings().key().isEmpty() && existing.isEncrypted(finished.record())) {
            throw new HlsFolder.UnusableException("The package is encrypted, but the new sound would not be. Call"
                    + " encryptedWith(...) with its key, or with a new one.", null);
        }
        for (String name : plan.record().folders().keySet()) {
            boolean isKnown = finished.record().folders().containsKey(name);
            if (isKnown && (finished.record().folders().get(name) != plan.record().folders().get(name)
                    || finished.master().lists(name) && !finished.master().hasTrack(name))) {
                throw new HlsFolder.UnusableException("\"" + name + "\" in the package has something of another kind."
                        + OTHER_FOLDER, null);
            }
            if (isKnown && finished.master().lists(name) && plan.settings().existing() != HlsPackage.Existing.ADD_OR_REPLACE) {
                throw new HlsFolder.UnusableException("The package already has a track in \"" + name + "\". To replace it,"
                        + " call addToExistingOrReplace()." + OTHER_FOLDER, null);
            }
            if (isKnown && existing.has(name)) {
                existing.requireOnlyTrack(name, finished.record().folders().get(name));
            }
            if (!isKnown && existing.has(name)) {
                throw new HlsFolder.UnusableException("The folder \"" + name + "\" is there already, but isn't part of"
                        + " the package. Move it away." + OTHER_FOLDER, null);
            }
        }
        try {
            HlsFolderPattern.checkTogether(List.copyOf(finished.record().with(plan.record()).folders().keySet()));
        } catch (IllegalArgumentException e) {
            throw new HlsFolder.UnusableException(e.getMessage(), e);
        }
    }

    @Override
    public void run(Ending ending, BooleanSupplier isAbandoned)
            throws FFmpegRun.UnfinishedException, FFmpegRun.AbandonedException {
        if (ending == Ending.STOPPED) {
            LOG.debug("The package in {} stays as it was, because the run was stopped.", folder);
            return;
        }
        try {
            addTracks(isAbandoned);
        } catch (HlsSwap.NotUndoneException e) {
            hasLostTrack = true;
            throw new FFmpegRun.UnfinishedException("The tracks couldn't be added, and the package in \"" + folder
                    + "\" is damaged: " + e.getMessage() + "\nClose the programs that use the folder. The next run that"
                    + " adds tracks puts the replaced ones back first, or do it yourself.", e);
        } catch (IOException | HlsFolder.UnusableException e) {
            throw new FFmpegRun.UnfinishedException("FFmpeg did its part, but the tracks couldn't be added to the package"
                    + " in \"" + folder + "\": " + e + "\nCheck the free space, and that no other program uses the"
                    + " folder. Then run it again.", e);
        }
    }

    private void addTracks(BooleanSupplier isAbandoned) throws IOException, HlsFolder.UnusableException,
            FFmpegRun.UnfinishedException, FFmpegRun.AbandonedException {
        HlsFolder.Finished finished = new HlsFolder(folder).readFinished();
        HlsPlaylists playlists = new HlsPlaylists(plan);
        playlists.checkTracks();
        playlists.encryptTracks(isAbandoned);
        Map<String, HlsTrackFiles> files = playlists.readTracks();
        if (files.isEmpty() && plan.subtitles().isEmpty()) {
            throw new FFmpegRun.UnfinishedException("The input gave no sound, so there is nothing to add. If only a part"
                    + " of it was asked for, that part may start after its end.", null);
        }
        List<HlsTrackFiles> oldSound = soundIn(finished.master().audioFolders());
        playlists.finishTracks(files, lengthOf(finished.record()));

        HlsMaster master = finished.master();
        master.requireVersion(plan.settings().format().playlistVersion());
        List<HlsTrack<AudioStream>> audible =
                plan.audio().stream().filter(track -> files.containsKey(track.folder())).toList();
        audible.forEach(track -> master.add(playlists.audio(track), track.folder()));
        plan.subtitles().forEach(track -> master.add(HlsPlaylists.subtitles(track), track.folder()));

        Map<String, HlsLayout.Content> added = new LinkedHashMap<>(plan.record().folders());
        added.keySet().removeIf(name -> plan.mediaFolders().contains(name) && !files.containsKey(name));
        HlsRecord record = finished.record().with(new HlsRecord(added));
        if (!audible.isEmpty()) {
            List<HlsTrackFiles> newSound = soundIn(
                    master.audioFolders().stream().filter(name -> !files.containsKey(name)).toList());
            newSound.addAll(files.values());
            master.countSound(
                    files.values().stream().map(HlsTrackFiles::codec).collect(Collectors.toSet()),
                    HlsTrackFiles.highestPeak(newSound) - HlsTrackFiles.highestPeak(oldSound),
                    HlsTrackFiles.highestAverage(newSound) - HlsTrackFiles.highestAverage(oldSound));
        }
        new HlsSwap(folder, plan, renaming).run(finished.record(), record, added, master.textWith(record));
    }

    private double lengthOf(HlsRecord record) throws IOException {
        List<String> media = new ArrayList<>();
        record.folders().forEach((name, content) -> {
            if (content == HlsLayout.Content.MEDIA) {
                media.add(name);
            }
        });
        return soundIn(media).stream().mapToDouble(HlsTrackFiles::seconds).max().orElseThrow(
                () -> new IOException("None of its playlists can be read."));
    }

    private List<HlsTrackFiles> soundIn(List<String> folders) throws IOException {
        List<HlsTrackFiles> tracks = new ArrayList<>();
        for (String name : folders) {
            HlsTrackFiles.readFinished(folder.resolve(name)).ifPresent(tracks::add);
        }
        return tracks;
    }

    /** The folder for FFmpeg goes, unless it has something in it that belongs to the package. */
    @Override
    public void close() {
        if (!hasLostTrack) {
            new HlsFolder(plan.folder()).deletePackage();
            try {
                Files.deleteIfExists(plan.folder());
            } catch (IOException e) {
                LOG.debug("{} stays. The next run deletes it.", plan.folder(), e);
            }
        }
        lock.close();
    }
}
