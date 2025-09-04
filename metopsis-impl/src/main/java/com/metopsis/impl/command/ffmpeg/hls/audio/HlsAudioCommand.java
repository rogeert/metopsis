package com.metopsis.impl.command.ffmpeg.hls.audio;

import com.github.kokorin.jaffree.LogLevel;
import com.github.kokorin.jaffree.ffmpeg.FFmpeg;
import com.github.kokorin.jaffree.ffmpeg.UrlInput;
import com.github.kokorin.jaffree.ffmpeg.UrlOutput;
import com.metopsis.api.exceptions.MetopsisIOException;
import com.metopsis.api.io.info.MediaInfo;
import com.metopsis.api.io.info.stream.AudioStream;
import com.metopsis.impl.command.argument.*;
import com.metopsis.impl.command.ffmpeg.hls.AbstractHlsCommand;
import com.metopsis.impl.command.ffmpeg.hls.config.HlsOutputConfig;
import com.metopsis.impl.job.progress.FfmpegJobProgress;
import lombok.NonNull;
import lombok.experimental.SuperBuilder;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;


@SuperBuilder
public class HlsAudioCommand extends AbstractHlsCommand {

    private final AudioCodec audioCodec;
    private final AudioStream stream;

    @Override
    public FFmpeg createCommand() {

        final Path completeOutputPath = resolveOutputPath().toAbsolutePath();

        final Duration totalDuration = Duration.ofSeconds((long) mediaInfo.getFormat().getDuration());

        return FFmpeg.atPath()
                .addInput(UrlInput.fromUrl(inputFile.toAbsolutePath().toString()))
                .setLogLevel(LogLevel.QUIET)
                .addArguments("-map", String.format("0:%d", stream.getIndex()))
                .addArgument("-vn") // Disable video, only audio will be extracted
                .addArguments(audioCodec.getKey(), audioCodec.getValue())
                .addArguments("-ac", "2")
                .addArguments("-f", "hls")
                .addArguments(segmentTime.getKey(), segmentTime.getValue())
                .addArguments(playlistType.getKey(), playlistType.getValue())
                .addArguments(segmentsListSize.getKey(), segmentsListSize.getValue())
                .addArguments(segmentFilename.getKey(), completeOutputPath.resolve(segmentFilename.getValue()).toString())
                .setProgressListener((progress) -> {
                    super.progressListeners.forEach(
                            listener -> listener.progress(FfmpegJobProgress.from(progress, totalDuration))
                    );
                })
                .addOutput(UrlOutput.toUrl(completeOutputPath.resolve(outputConfig.playlistName()).toString()));
    }

    @Override
    protected Path resolveOutputPath() {
        // Build the path using Path.resolve instead of FilenameUtils
        Path completeOutputPath = output
                .toAbsolutePath()
                .resolve(outputConfig.audioFolderName())
                .resolve(stream.getLanguage().toString().toLowerCase())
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

        private Presets() {}

        public static HlsAudioCommand acc(@NonNull final AudioStream stream, final @NonNull MediaInfo sourceInput, final HlsOutputConfig outputConfig) {

            return HlsAudioCommand.builder()
                    .stream(stream)
                    .inputFile(sourceInput.getFormat().getFilename())
                    .mediaInfo(sourceInput)
                    .output(outputConfig.baseOutputPath())
                    .segmentTime(HlsSegmentTime.S_5)
                    .playlistType(HlsPlaylistType.VOD)
                    .segmentFilename(HlsSegmentFilename.AAC_SEGMENT_FILENAME_5_FIGURES)
                    .segmentsListSize(HlsSegmentsListSize.ZERO)
                    .audioCodec(AudioCodec.AAC)
                    .outputConfig(outputConfig)
                    .buildCommand();
        }

    }
}
