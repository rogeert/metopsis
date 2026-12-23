package com.metopsis.core;

import com.metopsis.core.RunResult.Ending;
import java.io.IOException;

/** The end of a run that makes a package: its playlists, and then the folder is free for others. */
record HlsCompletion(HlsPlaylists playlists, HlsFolderLock lock) implements FFmpegRun.Completion {

    @Override
    public void run(Ending ending) throws FFmpegRun.UnfinishedException {
        try {
            playlists.write(ending == Ending.STOPPED);
        } catch (IOException e) {
            throw new FFmpegRun.UnfinishedException("FFmpeg did its part, but the playlists couldn't be written, so the package"
                    + " can't be played: " + e + "\nCheck the free space, and that no other program uses the folder."
                    + " Then run it again.", e);
        }
    }

    @Override
    public void close() {
        lock.close();
    }
}
