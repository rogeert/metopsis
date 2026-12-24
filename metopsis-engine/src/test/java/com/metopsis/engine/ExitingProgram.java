package com.metopsis.engine;

import com.metopsis.core.FFmpeg;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.stream.Stream;

/** Ends while one job runs and others wait, without closing the engine. Prints its processes and how the jobs ended. */
final class ExitingProgram {

    static final String RETURN = "return";
    static final String PROCESS = "process ";

    private static final Duration LONGEST_WAIT = Duration.ofSeconds(25);

    private ExitingProgram() {}

    public static void main(String[] args) throws InterruptedException {
        ChildProgram.endAfterLongestLife();
        JobEngine engine = JobEngine.create(FFmpeg.find(), EngineSettings.defaults().withMaxRunning(1));
        CountDownLatch working = new CountDownLatch(1);
        engine.addListener(job -> job.progress().ifPresent(progress -> working.countDown()));
        List<Job> jobs = Stream.of("running", "second", "third")
                .map(name -> engine.submit(name, RealEngineTest.slow(name + ".mkv")))
                .toList();
        working.await();
        ProcessHandle.current().descendants().forEach(process -> System.out.println(PROCESS + process.pid()));
        Runtime.getRuntime().addShutdownHook(new Thread(() -> printEndings(jobs)));
        if (args.length == 0) {
            System.exit(0);
        }
        // Otherwise main just returns, and the engine must not keep this program running.
    }

    /** Waits a limited time, because a program can't exit while a shutdown hook waits. */
    private static void printEndings(List<Job> jobs) {
        Thread waiting = Thread.ofPlatform().daemon().start(() -> jobs.forEach(job -> Uninterrupted.run(job::await)));
        Uninterrupted.run(() -> waiting.join(LONGEST_WAIT));
        jobs.stream().map(Job::snapshot).forEach(job -> System.out.println(
                job.name() + " " + job.state() + job.stopReason().map(reason -> " " + reason).orElse("")));
    }
}
