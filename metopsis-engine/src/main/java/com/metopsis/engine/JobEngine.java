package com.metopsis.engine;

import com.metopsis.core.FFmpeg;
import com.metopsis.core.FFmpegTask;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/**
 * Runs FFmpeg commands and HLS packages as jobs: a few at once, the others wait for their turn.
 *
 * <p>Use one engine for the whole program and close it at the end. All methods can be called from any thread. Jobs live
 * in memory, and the engine doesn't keep the program running: when the program exits, its jobs are stopped. So wait for
 * the jobs that matter before {@code main} returns.
 */
public final class JobEngine implements AutoCloseable {

    private final Listeners listeners;
    private final Timers timers;
    private final JobTable table;

    JobEngine(Runner runner, Timers timers, EngineSettings settings, ListenerLimits limits) {
        this.timers = timers;
        this.listeners = new Listeners(limits);
        listeners.add(new JobLog());
        this.table = new JobTable(runner, timers, settings, listeners);
    }

    /** An engine that runs 2 jobs at once and still lists the last 100 that have finished. */
    public static JobEngine create(FFmpeg ffmpeg) {
        return create(ffmpeg, EngineSettings.defaults());
    }

    /** An engine with other settings, such as {@code EngineSettings.defaults().withMaxRunning(4)}. */
    public static JobEngine create(FFmpeg ffmpeg, EngineSettings settings) {
        return new JobEngine(
                new FFmpegRunner(ffmpeg), new ThreadTimers(), Objects.requireNonNull(settings, "settings"),
                ListenerLimits.DEFAULTS);
    }

    /**
     * Adds a job. It starts at once if its turn has come, and otherwise after the jobs that were submitted before.
     * {@link JobRequest#withPriority} changes that order.
     *
     * <p>This doesn't wait for the start of FFmpeg, so the job is {@link JobState#QUEUED} at first, also if its turn
     * has come.
     *
     * @param name what to call the job, for people; several jobs can have the same name
     * @param task such as an {@code FFmpegCommand} or an {@code HlsPackage}. Whether it can work shows only when its
     *     turn comes
     * @throws IllegalArgumentException if the name is blank
     * @throws IllegalStateException if the engine is closed
     */
    public Job submit(String name, FFmpegTask task) {
        return submit(JobRequest.of(name, task));
    }

    /**
     * Adds a job with settings, as {@link #submit(String, FFmpegTask)} does.
     *
     * @throws IllegalArgumentException if a job with the same key hasn't ended yet, or its {@link TaskSource}
     *     still works; also if it depends on a job of another engine
     * @throws IllegalStateException if the engine is closed
     */
    public Job submit(JobRequest request) {
        return table.submit(Objects.requireNonNull(request, "request"));
    }

    /** All jobs that haven't finished and the last ones that have, in the order in which they were submitted. */
    public List<JobSnapshot> snapshots() {
        return table.snapshots();
    }

    /** The job with this number; empty if there never was one, or it finished so long ago that it is no longer kept. */
    public Optional<Job> find(JobId id) {
        return table.find(Objects.requireNonNull(id, "id"));
    }

    /**
     * The job with this key, or the newest if several had it. Empty if there never was one, or it finished so long ago
     * that it is no longer kept.
     */
    public Optional<Job> find(JobKey key) {
        return table.find(Objects.requireNonNull(key, "key"));
    }

    /** Stops every job, as {@link Job#stop()} does, without waiting for them to end. The engine takes new jobs. */
    public void stopAll() {
        table.stopAll();
    }

    /**
     * Tells a listener about every job from now on. To also know the jobs that are already there, call
     * {@link #snapshots()} after this.
     *
     * <p>The listener gets every change of state, in the order in which they happen; a job that is submitted is
     * reported as {@link JobState#QUEUED} first. If the listener is slow, it misses only progress that is out of date
     * by then. It can't slow down the jobs. If it throws, the first exception is logged and it still gets the next
     * changes. If it doesn't return for 10 seconds while more than 1000 changes wait, it is removed and a warning is
     * logged. If you add a listener again after it was removed during a call, the first new call can come before that
     * one returns.
     *
     * @throws IllegalArgumentException if the listener was already added
     * @throws IllegalStateException if the engine is closed
     */
    public void addListener(JobListener listener) {
        table.addListener(Objects.requireNonNull(listener, "listener"));
    }

    /**
     * Stops telling a listener about jobs. Changes that wait for it are dropped; only a call that has already begun can
     * still go on after this returns.
     *
     * @param listener the same object that was added
     * @throws IllegalArgumentException if the listener was never added
     */
    public void removeListener(JobListener listener) {
        listeners.remove(Objects.requireNonNull(listener, "listener"));
    }

    /** Whether it takes no more jobs, because it was closed or the program is exiting. */
    public boolean isClosed() {
        return table.isClosed();
    }

    /**
     * Stops every job and returns when all have ended. That usually takes a moment, but can take about 30 seconds if
     * FFmpeg doesn't react and a package is being encrypted. This also waits for an FFmpeg that is just being started.
     * Jobs that wait for their turn are cancelled. An interrupt doesn't end this early, but is kept.
     *
     * <p>Then waits up to 5 seconds until the listeners have received the last changes. A listener may close the engine
     * itself; it gets the last changes after that.
     *
     * <p>A {@link TaskSource} that is working is interrupted, and this waits until it returns.
     *
     * @throws IllegalStateException if a {@link TaskSource} of this engine calls it, which would wait for itself
     */
    @Override
    public void close() {
        List<Uninterrupted.Wait> endings = table.close();
        listeners.whileClosing(() -> {
            endings.forEach(Uninterrupted::run);
            timers.close();
            listeners.finish();
        });
    }
}
