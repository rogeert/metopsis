package com.metopsis.core;

import com.metopsis.core.RunResult.Ending;
import java.io.IOException;
import java.util.Optional;

/**
 * The end of a run that makes a package: its playlists, and then the folder is free for others.
 *
 * @param emptiedOnFailure the folder, if nothing but this run can have written there and a failure should leave nothing
 */
record HlsCompletion(HlsPlaylists playlists, HlsFolderLock lock, Optional<HlsFolder> emptiedOnFailure)
        implements FFmpegRun.Completion {

    @Override
    public void run(Ending ending) throws FFmpegRun.UnfinishedException {
        try {
            playlists.write(ending == Ending.STOPPED);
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
        lock.close();
    }
}
