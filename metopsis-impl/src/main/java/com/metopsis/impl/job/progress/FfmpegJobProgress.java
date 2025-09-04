package com.metopsis.impl.job.progress;

import com.github.kokorin.jaffree.ffmpeg.FFmpegProgress;
import com.metopsis.api.job.progress.JobProgress;
import lombok.Builder;
import lombok.NonNull;

import java.time.Duration;
import java.util.Optional;
import java.util.concurrent.TimeUnit;

/**
 * Represents the progress of a job, including various metrics such as percentage completed,
 * size, total duration, speed, frames per second (fps), total frames, bitrate, and estimated time remaining.
 */
@Builder(access = lombok.AccessLevel.PRIVATE)
public class FfmpegJobProgress implements JobProgress {

    private double percentage;
    private Long size;
    private Duration totalDuration;
    private Double speed;
    private Double fps;
    private Long frames;
    private Double bitrate;
    private Duration estimatedTimeRemaining;

    public static FfmpegJobProgress from(@NonNull final FFmpegProgress progress, @NonNull Duration totalDuration) {

        if (totalDuration.isNegative() || totalDuration.isZero()) {
            throw new IllegalArgumentException("Total duration must be positive");
        }

        long durationMs = Optional.ofNullable(progress.getTime(TimeUnit.MILLISECONDS))
                .orElse(0L);
        double percentage = calculatePercentage(durationMs, totalDuration);
        Duration estimatedTimeRemaining = calculateTimeRemaining(durationMs, progress.getSpeed(), totalDuration);

        return FfmpegJobProgress.builder()
                .percentage(percentage)
                .size(progress.getSize())
                .speed(progress.getSpeed())
                .fps(progress.getFps())
                .frames(progress.getFrame())
                .bitrate(progress.getBitrate())
                .estimatedTimeRemaining(estimatedTimeRemaining)
                .build();
    }

    private static double calculatePercentage(long currentTimeMs, Duration totalDuration) {
        double percentage = 100.0 * currentTimeMs / totalDuration.toMillis();
        return Math.round(percentage * 100.0) / 100.0; // 2 decimal places
    }

    private static Duration calculateTimeRemaining(
            long currentTimeMs,
            Double speed,
            Duration totalDuration
    ) {
        if (speed == null || speed <= 0) {
            return Duration.ZERO;
        }
        long remainingTimeMs =
                (long) ((totalDuration.toMillis() - currentTimeMs) / speed);
        return Duration.ofMillis(remainingTimeMs);
    }

    @Override
    public double getPercentage() {
        return percentage;
    }

    @Override
    public Duration getTotalDuration() {
        return totalDuration;
    }

    @Override
    public double getSpeed() {
        return speed != null ? speed : 0.0;
    }

    @Override
    public double getFps() {
        return fps != null ? fps : 0.0;
    }

    @Override
    public long getFrames() {
        return frames != null ? frames : 0L;
    }

    @Override
    public long getSize() {
        return size != null ? size : 0L;
    }

    @Override
    public double getBitrate() {
        return bitrate != null ? bitrate : 0.0;
    }

    @Override
    public Duration getEstimatedTimeRemaining() {
        return estimatedTimeRemaining != null ? estimatedTimeRemaining : Duration.ZERO;
    }
}