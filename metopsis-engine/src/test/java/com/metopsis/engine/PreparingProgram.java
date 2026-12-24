package com.metopsis.engine;

import com.metopsis.core.FFmpeg;
import com.metopsis.core.FFmpegTask;
import java.nio.file.Path;
import java.util.concurrent.CountDownLatch;

/** Exits while the source of a job looks at a film again and again, without closing the engine. Prints how it ended. */
final class PreparingProgram {

    private PreparingProgram() {}

    public static void main(String[] args) throws InterruptedException {
        ChildProgram.endAfterLongestLife();
        FFmpeg ffmpeg = FFmpeg.find();
        JobEngine engine = JobEngine.create(ffmpeg);
        CountDownLatch working = new CountDownLatch(1);
        Job job = engine.submit(JobRequest.of("film", () -> probeForEver(ffmpeg, Path.of(args[0]), working)));
        working.await();
        Runtime.getRuntime().addShutdownHook(new Thread(() -> {
            Uninterrupted.run(job::await);
            System.out.println(job.snapshot().state() + job.snapshot().stopReason().map(why -> " " + why).orElse(""));
        }));
        System.exit(0);
    }

    /** Until core refuses to, because the program exits. */
    private static FFmpegTask probeForEver(FFmpeg ffmpeg, Path film, CountDownLatch working)
            throws InterruptedException {
        while (true) {
            ffmpeg.probe(film);
            working.countDown();
        }
    }
}
