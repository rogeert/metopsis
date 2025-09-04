package com.metopsis.examples.ffmpeg.hls.video;

import com.github.kokorin.jaffree.ffmpeg.FFmpegResult;
import com.github.kokorin.jaffree.ffprobe.FFprobeResult;
import com.metopsis.api.io.info.MediaInfo;
import com.metopsis.api.job.DefaultJobEvent;
import com.metopsis.api.job.JobLevelPriority;
import com.metopsis.api.job.executor.JobExecutor;
import com.metopsis.api.job.progress.JobProgress;
import com.metopsis.api.job.pubsub.EventPublisher;
import com.metopsis.impl.command.ffmpeg.FfmpegCommand;
import com.metopsis.impl.command.ffmpeg.hls.audio.HlsAudioCommand;
import com.metopsis.impl.command.ffmpeg.hls.config.HlsOutputConfig;
import com.metopsis.impl.command.ffmpeg.hls.config.MetopsisHlsOutputConfig;
import com.metopsis.impl.command.ffmpeg.hls.video.HlsVideoCommand;
import com.metopsis.impl.command.ffprobe.FfprobeCommand;
import com.metopsis.impl.command.ffprobe.SourceInfoCommand;
import com.metopsis.impl.io.MediaInputInfo;
import com.metopsis.impl.job.FfmpegHlsJob;
import com.metopsis.impl.job.FfmpegJob;
import com.metopsis.impl.job.execuutor.AbstractJobExecutor;
import com.metopsis.impl.job.progress.DefaultProgressListener;
import com.metopsis.impl.job.queue.PriorityJobQueue;
import com.metopsis.impl.job.statemachine.JobMachineState;
import com.metopsis.impl.job.statemachine.JobStateMachineFactory;
import com.metopsis.impl.mapper.MediaInputInfoMapper;
import com.metopsis.impl.pubsub.FfmpegJobEventListener;
import com.metopsis.impl.pubsub.JobEventPublisher;
import com.metopsis.properties.config.factory.ConfigurableObjectFactory;
import com.metopsis.properties.mapped.VideoFiles;
import lombok.extern.slf4j.Slf4j;

import java.time.Duration;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicReference;

@Slf4j
public class MultipleHlsVideoExports {


    public final JobExecutor<FfmpegJob, FFmpegResult> jobExecutor;
    public final JobMachineState jobMachineState;
    public final EventPublisher<FfmpegJobEventListener, FfmpegJob> jobEventPublisher;

    public final HlsOutputConfig hlsOutputConfig = MetopsisHlsOutputConfig.builder()
            .baseOutputPath("/Users/rogeert/Desktop/hls_videos/")
            .streamingBaseUrl("http://localhost:8080/streaming/")
            .encryptionKey("")
            .build();

    public MultipleHlsVideoExports(){
        this.jobEventPublisher = new JobEventPublisher();
        this.jobMachineState = new JobStateMachineFactory().createStateMachine();
        jobMachineState.setJobEventPublisher(jobEventPublisher);

        this.jobExecutor = new AbstractJobExecutor(6, Duration.ofMillis(2000), jobMachineState, PriorityJobQueue.getInstance());

    }


    public static void main(String[] args) {

        final VideoFiles videoFiles = ConfigurableObjectFactory.create(VideoFiles.class);

        final FfprobeCommand sourceInfoCommand = SourceInfoCommand.builder()
                .input(videoFiles.getLargeVideoFile().toAbsolutePath().toString())
                .build();
        final FFprobeResult result = sourceInfoCommand.execute();

        final MediaInputInfoMapper mediaInputInfoMapper = new MediaInputInfoMapper();

        MediaInfo mediaInfo = mediaInputInfoMapper.map(result);

        MediaInputInfo sourceInput = new MediaInputInfo(videoFiles.getLargeVideoFile().toFile(), mediaInfo);

        final MultipleHlsVideoExports exporter = new MultipleHlsVideoExports();

        registerEvents(exporter);

        queueHls1080VideoJob(exporter, sourceInput);
        queueHlsAudioJob(exporter, sourceInput);
    }

    public static void queueHls1080VideoJob(MultipleHlsVideoExports exporter, MediaInputInfo input) {
        final FfmpegCommand videoHlsCommand = HlsVideoCommand.Presets.q1080p(input, exporter.hlsOutputConfig);
        final FfmpegJob job = FfmpegHlsJob.builder()
                        .priority(new AtomicReference<>(JobLevelPriority.CRITICAL))
                        .command(videoHlsCommand)
                        .build();
        job.setProgressListener(new DefaultProgressListener(exporter.jobMachineState, job));
        exporter.jobMachineState.transition(job, DefaultJobEvent.CREATE);
        PriorityJobQueue.getInstance().addJob(job);
    }

    public static void queueHlsAudioJob(MultipleHlsVideoExports exporter, MediaInputInfo input) {
        final FfmpegCommand hlsAudioCommand = HlsAudioCommand.Presets.acc(input.getInputInfo().getAudioStreams().getFirst(), input, exporter.hlsOutputConfig);
        final FfmpegJob job = FfmpegHlsJob.builder()
                .priority(new AtomicReference<>(JobLevelPriority.HIGH))
                .command(hlsAudioCommand)
                .build();
        job.setProgressListener(new DefaultProgressListener(exporter.jobMachineState, job));
        exporter.jobMachineState.transition(job, DefaultJobEvent.CREATE);
        PriorityJobQueue.getInstance().addJob(job);
    }

    public static void registerEvents(MultipleHlsVideoExports exporter) {
        exporter.jobEventPublisher.register(DefaultJobEvent.START,
                (event, job) -> log.info("Job started: {}", job.getId())
        );

        exporter.jobEventPublisher.register(DefaultJobEvent.PROGRESS_UPDATE,
                (event, job) -> {
                    Optional<JobProgress> progress = job.getProgress();
                    progress.ifPresent(jobProgress -> {
                        log.info("Job {} progress at: {}%", job.getId(), jobProgress.getPercentage());
                        log.info("Job {} speed: {}", job.getId(), jobProgress.getSpeed());
                        final Duration estTime = jobProgress.getEstimatedTimeRemaining();
                        final int hours = estTime.toHoursPart();
                        final int minutes = estTime.toMinutesPart();
                        final int seconds = estTime.toSecondsPart();
                        log.info("Job {} time: {}:{}:{}", job.getId(), hours, minutes, seconds);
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
