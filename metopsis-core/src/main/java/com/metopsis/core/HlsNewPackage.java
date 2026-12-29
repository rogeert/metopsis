package com.metopsis.core;

import com.metopsis.core.RunResult.Ending;
import java.io.IOException;
import java.util.Optional;
import java.util.function.BooleanSupplier;

/**
 * The end of a run that makes a package: its playlists, and then the folder is free for others.
 *
 * @param emptiedOnFailure the folder, if nothing but this run can have written there and a failure should leave nothing
 */
record HlsNewPackage(HlsPlaylists playlists, HlsFolderLock lock, Optional<HlsFolder> emptiedOnFailure)
        implements HlsCompletion {

    /** @throws HlsFolder.UnusableException if the folder can't be used. Then nothing has changed */
    static HlsNewPackage prepare(HlsPlan plan) throws HlsFolder.UnusableException {
        HlsFolder folder = new HlsFolder(plan.folder());
        boolean cleansUp = plan.settings().deletesOnFailure() && !plan.settings().overwrites();
        return new HlsNewPackage(
                new HlsPlaylists(plan), folder.prepare(plan), cleansUp ? Optional.of(folder) : Optional.empty());
    }

    @Override
    public void run(Ending ending, BooleanSupplier isAbandoned)
            throws FFmpegRun.UnfinishedException, FFmpegRun.AbandonedException {
        try {
            playlists.write(ending == Ending.STOPPED, isAbandoned);
        } catch (IOException e) {
            failedAfter(ending);
            throw new FFmpegRun.UnfinishedException("FFmpeg did its part, but the playlists couldn't be written, so the"
                    + " package can't be played: " + e + "\nCheck the free space, and that no other program uses the"
                    + " folder. Then run it again.", e);
        } catch (FFmpegRun.UnfinishedException e) {
            failedAfter(ending);
            throw e;
        }
    }

    /** What was stopped stays, whatever comes of it. */
    private void failedAfter(Ending ending) {
        if (ending == Ending.COMPLETED) {
            failed();
        }
    }

    @Override
    public void failed() {
        emptiedOnFailure.ifPresent(HlsFolder::deletePackage);
    }

    @Override
    public void close() {
        playlists.deleteIfReadable();
        lock.close();
    }
}
