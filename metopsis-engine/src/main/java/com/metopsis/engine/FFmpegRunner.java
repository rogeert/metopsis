package com.metopsis.engine;

import com.metopsis.core.FFmpeg;
import com.metopsis.core.FFmpegException;
import com.metopsis.core.FFmpegFailedException;
import com.metopsis.core.FFmpegProcess;
import com.metopsis.core.FFmpegRun;
import com.metopsis.core.FFmpegTask;
import com.metopsis.core.Progress;
import com.metopsis.core.RunLog;
import java.util.Objects;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.function.Consumer;

/** Runs commands with core. The only class of the engine that knows how core reports problems. */
final class FFmpegRunner implements Runner {

    private final FFmpeg ffmpeg;

    FFmpegRunner(FFmpeg ffmpeg) {
        this.ffmpeg = Objects.requireNonNull(ffmpeg, "ffmpeg");
    }

    @Override
    public RunStart start(FFmpegTask task, Consumer<Progress> progress) {
        try {
            return new RunStart.Started(new CoreRun(ffmpeg.start(task, progress)));
        } catch (FFmpegException | IllegalArgumentException e) {
            return new RunStart.NotStarted(new JobFailure(e.getMessage(), OptionalInt.empty()));
        } catch (IllegalStateException e) {
            // Core documents this for one case only: the program is exiting.
            return new RunStart.Exiting();
        }
    }

    /** Java tells this only when a hook is added or removed. This one was never added. */
    @Override
    public boolean isExiting() {
        try {
            Runtime.getRuntime().removeShutdownHook(new Thread());
            return false;
        } catch (IllegalStateException e) {
            return true;
        }
    }

    private record CoreRun(FFmpegRun run) implements ActiveRun {

        @Override
        public void stop() {
            run.stop();
        }

        @Override
        public Optional<FFmpegProcess> process() {
            return run.process();
        }

        @Override
        public RunLog log() {
            return run.log();
        }

        @Override
        public RunEnd awaitEnd() throws InterruptedException {
            try (run) {
                return new RunEnd.Ended(run.await());
            } catch (FFmpegFailedException e) {
                return new RunEnd.Failed(
                        new JobFailure(e.getMessage(), e.exitCode()), e.errors(), e.stoppedBySignal());
            }
        }
    }
}
