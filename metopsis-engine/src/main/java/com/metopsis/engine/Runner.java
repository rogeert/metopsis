package com.metopsis.engine;

import com.metopsis.core.FFmpegTask;
import com.metopsis.core.Progress;
import java.util.function.Consumer;

/** Starts commands. Between the engine and core, so that tests can run jobs without FFmpeg. */
interface Runner {

    /**
     * Starts a task and returns without waiting for its end.
     *
     * @param progress gets the progress on another thread, for the last time before the run has ended
     */
    RunStart start(FFmpegTask task, Consumer<Progress> progress);

    /** Whether the program is exiting, so that nothing is started any more. */
    boolean isExiting();
}
