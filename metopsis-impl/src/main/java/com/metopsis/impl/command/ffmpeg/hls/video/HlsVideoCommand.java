package com.metopsis.impl.command.ffmpeg.hls.video;

import com.github.kokorin.jaffree.LogLevel;
import com.github.kokorin.jaffree.ffmpeg.FFmpeg;
import com.github.kokorin.jaffree.ffmpeg.UrlInput;
import com.github.kokorin.jaffree.ffmpeg.UrlOutput;
import com.metopsis.api.exceptions.MetopsisIOException;
import com.metopsis.api.io.info.MediaInfo;
import com.metopsis.impl.command.argument.*;
import com.metopsis.impl.command.ffmpeg.hls.AbstractHlsCommand;
import com.metopsis.impl.command.ffmpeg.hls.config.HlsOutputConfig;
import com.metopsis.impl.enums.VideoQuality;
import com.metopsis.impl.job.progress.FfmpegJobProgress;
import lombok.NonNull;
import lombok.experimental.SuperBuilder;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;

@SuperBuilder
public class HlsVideoCommand extends AbstractHlsCommand {

    @NonNull
    private VideoScaleFilter videoScaleFilter;
    @NonNull
    private VideoBitRate videoBitRate;
    @NonNull
    private VideoCodec videoCodec;
    @NonNull
    private VideoQuality videoQuality;

    @Override
    protected FFmpeg createCommand() {

        final Path videoPath = resolveOutputPath();

        final Duration totalDuration = Duration.ofSeconds((long) mediaInfo.getFormat().getDuration());

        return FFmpeg.atPath()
                .addInput(UrlInput.fromUrl(inputFile.toAbsolutePath().toString()))
                .setLogLevel(LogLevel.QUIET)
                .addArguments("-map", "0:v:0")
                .addArguments(videoCodec.getKey(), videoCodec.getValue())
                .addArguments("-pix_fmt", "yuv420p")
                .addArguments(videoBitRate.getKey(), videoBitRate.getValue())
                .addArguments(videoScaleFilter.getKey(), videoScaleFilter.getValue())
                .addArguments("-f", "hls")
                .addArguments(segmentTime.getKey(), segmentTime.getValue())
                .addArguments(playlistType.getKey(), playlistType.getValue())
                .addArguments(segmentsListSize.getKey(), segmentsListSize.getValue())
                .addArguments(segmentFilename.getKey(), videoPath.resolve(segmentFilename.getValue()).toString())
                .setProgressListener(progress -> progressListeners.forEach(
                        listener -> listener.progress(FfmpegJobProgress.from(progress, totalDuration))
                ))
                .addOutput(UrlOutput.toUrl(videoPath.resolve(outputConfig.playlistName()).toString()));
    }

    @Override
    protected Path resolveOutputPath() {
        // Build the path using Path.resolve instead of FilenameUtils
        Path completeOutputPath = output
                .toAbsolutePath()
                .resolve(outputConfig.videoFolderName())
                .resolve(videoQuality.toString().toLowerCase())
                .normalize();

        // Create directories if they don't exist
        try {
            Files.createDirectories(completeOutputPath);
        } catch (IOException e) {
            throw new MetopsisIOException(
                    "Failed to create output directory: " + completeOutputPath, e
            );
        }

        return completeOutputPath;
    }

    public static class Presets {

        private Presets() {
            // Prevent instantiation
        }


        public static HlsVideoCommand q1080p(final @NonNull MediaInfo sourceInput, final @NonNull HlsOutputConfig outputConfig) {
            return HlsVideoCommand.builder()
                    .inputFile(sourceInput.getFormat().getFilename())
                    .output(outputConfig.baseOutputPath())
                    .outputConfig(outputConfig)
                    .mediaInfo(sourceInput)
                    .videoQuality(VideoQuality.Q_1080P)
                    .segmentTime(HlsSegmentTime.S_5)
                    .playlistType(HlsPlaylistType.VOD)
                    .segmentFilename(HlsSegmentFilename.TS_SEGMENT_FILENAME_5_FIGURES)
                    .segmentsListSize(HlsSegmentsListSize.ZERO)
                    .videoScaleFilter(VideoScaleFilter.S_1920_1080)
                    .videoBitRate(VideoBitRate.B_2_5M)
                    .videoCodec(VideoCodec.H264)
                    .buildCommand();
        }

        public static HlsVideoCommand q720p(final @NonNull MediaInfo sourceInput, final @NonNull HlsOutputConfig outputConfig) {
            return HlsVideoCommand.builder()
                    .inputFile(sourceInput.getFormat().getFilename())
                    .output(outputConfig.baseOutputPath())
                    .outputConfig(outputConfig)
                    .mediaInfo(sourceInput)
                    .videoQuality(VideoQuality.Q_720P)
                    .segmentTime(HlsSegmentTime.S_5)
                    .playlistType(HlsPlaylistType.VOD)
                    .segmentFilename(HlsSegmentFilename.TS_SEGMENT_FILENAME_5_FIGURES)
                    .segmentsListSize(HlsSegmentsListSize.ZERO)
                    .videoScaleFilter(VideoScaleFilter.S_1280_720)
                    .videoBitRate(VideoBitRate.B_1M)
                    .videoCodec(VideoCodec.H264)
                    .build();
        }

        public static HlsVideoCommand q480p(final @NonNull MediaInfo sourceInput, final @NonNull HlsOutputConfig outputConfig) {
            return HlsVideoCommand.builder()
                    .inputFile(sourceInput.getFormat().getFilename())
                    .output(outputConfig.baseOutputPath())
                    .outputConfig(outputConfig)
                    .mediaInfo(sourceInput)
                    .videoQuality(VideoQuality.Q_480P)
                    .segmentTime(HlsSegmentTime.S_5)
                    .playlistType(HlsPlaylistType.VOD)
                    .segmentFilename(HlsSegmentFilename.TS_SEGMENT_FILENAME_5_FIGURES)
                    .segmentsListSize(HlsSegmentsListSize.ZERO)
                    .videoScaleFilter(VideoScaleFilter.S_854_480)
                    .videoBitRate(VideoBitRate.B_500K)
                    .videoCodec(VideoCodec.H264)
                    .build();
        }
    }

}
