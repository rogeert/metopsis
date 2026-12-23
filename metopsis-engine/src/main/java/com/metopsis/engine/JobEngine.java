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
 *
 * <p>While FFmpeg is being started, other calls to the engine and its jobs wait. That usually takes a few hundredths of
 * a second. Replacing a large HLS package takes longer, above all in a network folder.
 */
public final class JobEngine implements AutoCloseable {

    private final Listeners listeners;
    private final JobTable table;

    JobEngine(Runner runner, EngineSettings settings, ListenerLimits limits) {
        this.listeners = new Listeners(limits);
        this.table = new JobTable(runner, settings, listeners);
    }

    /** An engine that runs 2 jobs at once and still lists the last 100 that have finished. */
    public static JobEngine create(FFmpeg ffmpeg) {
        return create(ffmpeg, EngineSettings.defaults());
    }

    /** An engine with other settings, such as {@code EngineSettings.defaults().withMaxRunning(4)}. */
    public static JobEngine create(FFmpeg ffmpeg, EngineSettings settings) {
        return new JobEngine(
                new FFmpegRunner(ffmpeg), Objects.requireNonNull(settings, "settings"), ListenerLimits.DEFAULTS);
    }

    /**
     * Adds a job. It starts at once if its turn has come, and otherwise after the jobs that were submitted before.
     *
     * <p>At its start, core looks whether the output exists. Meanwhile nothing else happens in this engine, so it stands
     * still if that disk doesn't answer.
     *
     * @param name what to call the job, for people; several jobs can have the same name
     * @param task an {@code FFmpegCommand} or an {@code HlsPackage}. Whether it can work shows only when its turn comes
     * @throws IllegalArgumentException if the name is blank
     * @throws IllegalStateException if the engine is closed
     */
    public Job submit(String name, FFmpegTask task) {
        if (name.isBlank()) {
            throw new IllegalArgumentException("A job needs a name that isn't blank, so that people can recognise it.");
        }
        return table.submit(name, Objects.requireNonNull(task, "task"));
    }

    /** All jobs that haven't finished and the last ones that have, in the order in which they were submitted. */
    public List<JobSnapshot> snapshots() {
        return table.snapshots();
    }

    /** The job with this number; empty if there never was one, or it finished so long ago that it is no longer kept. */
    public Optional<Job> find(JobId id) {
        return table.find(Objects.requireNonNull(id, "id"));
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

    /**
     * Stops every job and returns when all have ended. That usually takes a moment, but can take about 20 seconds if
     * FFmpeg doesn't react. Jobs that wait for their turn are cancelled. An interrupt doesn't end this early, but is
     * kept.
     *
     * <p>Then waits up to 5 seconds until the listeners have received the last changes. A listener may close the engine
     * itself; it gets the last changes after that.
     */
    @Override
    public void close() {
        List<Job> ending = table.close();
        listeners.whileClosing(() -> {
            ending.forEach(job -> Uninterrupted.run(job::await));
            listeners.finish();
        });
    }
}
