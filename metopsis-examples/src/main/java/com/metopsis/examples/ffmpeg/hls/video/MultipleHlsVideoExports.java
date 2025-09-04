package com.metopsis.examples.ffmpeg.hls.video;

import com.metopsis.api.io.info.MediaInfo;
import com.metopsis.api.job.DefaultJobEvent;
import com.metopsis.api.job.Job;
import com.metopsis.api.job.JobLevelPriority;
import com.metopsis.api.job.executor.JobExecutor;
import com.metopsis.api.job.pubsub.EventPublisher;
import com.metopsis.impl.command.ffmpeg.hls.audio.HlsAudioCommand;
import com.metopsis.impl.command.ffmpeg.hls.config.HlsOutputConfig;
import com.metopsis.impl.command.ffmpeg.hls.config.MetopsisHlsOutputConfig;
import com.metopsis.impl.command.ffmpeg.hls.video.HlsVideoCommand;
import com.metopsis.impl.command.ffprobe.SourceInfoCommand;
import com.metopsis.impl.job.FfmpegJob;
import com.metopsis.impl.job.execuutor.AbstractJobExecutor;
import com.metopsis.impl.job.queue.PriorityJobQueue;
import com.metopsis.impl.job.statemachine.JobMachineState;
import com.metopsis.impl.job.statemachine.JobStateMachineFactory;
import com.metopsis.impl.pubsub.FfmpegJobEventListener;
import com.metopsis.impl.pubsub.JobEventPublisher;
import com.metopsis.properties.config.factory.ConfigurableObjectFactory;
import com.metopsis.properties.mapped.VideoFiles;
import lombok.extern.slf4j.Slf4j;

import java.nio.file.Path;
import java.time.Duration;
import java.util.concurrent.atomic.AtomicReference;

@Slf4j
public class MultipleHlsVideoExports {


    public final JobExecutor<Job> jobExecutor;
    public final JobMachineState jobMachineState;
    public final EventPublisher<FfmpegJobEventListener, Job> jobEventPublisher;

    public final HlsOutputConfig hlsOutputConfig = MetopsisHlsOutputConfig.builder()
            .baseOutputPath(Path.of("/Users/rogeert/Desktop/hls_videos/"))
            .streamingBaseUrl("http://localhost:8080/streaming/")
            .encryptionKey("")
            .build();

    public MultipleHlsVideoExports(){
        this.jobEventPublisher = new JobEventPublisher();
        this.jobMachineState = new JobStateMachineFactory().createStateMachine();
        jobMachineState.setJobEventPublisher(jobEventPublisher);

        this.jobExecutor = new AbstractJobExecutor<>(6, Duration.ofMillis(2000), jobMachineState, PriorityJobQueue.getInstance());

    }


    public static void main(String[] args) {

        final VideoFiles videoFiles = ConfigurableObjectFactory.create(VideoFiles.class);

        final SourceInfoCommand sourceInfoCommand = SourceInfoCommand.builder()
                .inputFile(videoFiles.getLargeVideoFile().toAbsolutePath())
                .build();
        final MediaInfo mediaInfo = sourceInfoCommand.execute();

        final MultipleHlsVideoExports exporter = new MultipleHlsVideoExports();

        log.info("Registering event listeners");
        registerEvents(exporter);

        log.info("Starting job executor");
        queueHls1080VideoJob(exporter, mediaInfo);
        //queueHlsAudioJob(exporter, mediaInfo);
    }

    public static void queueHls1080VideoJob(MultipleHlsVideoExports exporter, MediaInfo input) {
        final HlsVideoCommand videoHlsCommand = HlsVideoCommand.Presets.q480p(input, exporter.hlsOutputConfig);
        final FfmpegJob job = FfmpegJob.builder()
                        .priority(new AtomicReference<>(JobLevelPriority.CRITICAL))
                        .stateMachine(exporter.jobMachineState)
                        .command(videoHlsCommand)
                        .buildJob();

        job.queue(PriorityJobQueue.getInstance());
    }

    public static void queueHlsAudioJob(MultipleHlsVideoExports exporter, MediaInfo input) {
        final HlsAudioCommand hlsAudioCommand = HlsAudioCommand.Presets.acc(input.getAudioStreams().getFirst(), input, exporter.hlsOutputConfig);
        final FfmpegJob job = FfmpegJob.builder()
                .priority(new AtomicReference<>(JobLevelPriority.HIGH))
                .stateMachine(exporter.jobMachineState)
                .command(hlsAudioCommand)
                .buildJob();

        job.queue(PriorityJobQueue.getInstance());
    }

    public static void registerEvents(MultipleHlsVideoExports exporter) {
        exporter.jobEventPublisher.register(DefaultJobEvent.START,
                (event, job) -> log.info("Job started: {}", job.getId())
        );

        exporter.jobEventPublisher.register(DefaultJobEvent.PROGRESS_UPDATE,
                (event, job) -> {
                    job.getProgress().ifPresent(jobProgress -> {
                        log.info("Job {}", job.getId());
                        log.info("Progress at: {}%", jobProgress.getPercentage());
                        log.info("Speed: {}", jobProgress.getSpeed());
                        final Duration estTime = jobProgress.getEstimatedTimeRemaining();
                        final int hours = estTime.toHoursPart();
                        final int minutes = estTime.toMinutesPart();
                        final int seconds = estTime.toSecondsPart();
                        log.info("Remaining time: {}:{}:{}", hours, minutes, seconds);
                        log.info("---------------------------------------------------------");
                    });
                },
                Duration.ofSeconds(10)
        );
        exporter.jobEventPublisher.register(DefaultJobEvent.COMPLETE,
                (event, job) -> log.info("Job completed: {}", job.getId())
        );
        exporter.jobEventPublisher.register(DefaultJobEvent.FAIL,
                (event, job) -> log.error("Job failed: {}", job.getId())
        );
        exporter.jobEventPublisher.register(DefaultJobEvent.CANCEL,
                (event, job) -> log.warn("Job cancelled: {}", job.getId())
        );
        exporter.jobEventPublisher.register(DefaultJobEvent.CHANGE_PRIORITY,
                (event, job) -> log.info("Job priority changed: {}", job.getId())
        );
    }
}
