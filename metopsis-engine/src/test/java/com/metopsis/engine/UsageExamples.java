package com.metopsis.engine;

import com.metopsis.core.AudioCodec;
import com.metopsis.core.FFmpeg;
import com.metopsis.core.FFmpegCommand;
import com.metopsis.core.Input;
import com.metopsis.core.Output;
import com.metopsis.core.VideoCodec;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** The examples of the specification, as a program of their own, because they use files in the current folder. */
final class UsageExamples {

    private UsageExamples() {}

    public static void main(String[] args) throws InterruptedException {
        ChildProgram.endAfterLongestLife();
        FFmpegCommand command = FFmpegCommand.of(
                Input.of(Path.of("holiday.mkv")),
                Output.of(Path.of("holiday.mp4")).videoCodec(VideoCodec.H264).crf(23).audioCodec(AudioCodec.AAC));

        try (JobEngine engine = JobEngine.create(FFmpeg.find())) {
            Job job = engine.submit("Holiday film", command);
            JobSnapshot end = job.await();
            System.out.println(end.name() + ": " + end.state());
        }

        FFmpeg ffmpeg = FFmpeg.find();
        try (JobEngine engine = JobEngine.create(ffmpeg, EngineSettings.defaults().withMaxRunning(4))) {
            engine.addListener(job -> System.out.println(job.id() + " " + job.name() + " " + job.state()
                    + job.progress().map(progress -> " at " + progress.time()).orElse("")));
            queueMany(engine);
            listFindAndStop(engine);
        }
    }

    private static void queueMany(JobEngine engine) throws InterruptedException {
        Map<String, FFmpegCommand> commands = new LinkedHashMap<>();
        commands.put("Copy", FFmpegCommand.raw("-i", "holiday.mkv", "-c", "copy", "copy.mkv"));
        commands.put("Missing", FFmpegCommand.raw("-i", "missing.mkv", "never.mkv"));

        List<Job> jobs = commands.entrySet().stream()
                .map(entry -> engine.submit(entry.getKey(), entry.getValue()))
                .toList();

        for (Job job : jobs) {
            JobSnapshot end = job.await();
            end.failure().ifPresent(failure -> System.out.println(end.name() + " failed: " + failure.message()));
        }
    }

    private static void listFindAndStop(JobEngine engine) {
        engine.snapshots().forEach(job -> System.out.println(job.id() + "  " + job.state() + "  " + job.name()));

        engine.find(new JobId(7)).ifPresent(Job::stop);
        engine.stopAll();
    }
}
