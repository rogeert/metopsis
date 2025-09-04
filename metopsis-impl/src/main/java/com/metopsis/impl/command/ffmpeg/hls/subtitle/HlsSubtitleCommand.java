package com.metopsis.impl.command.ffmpeg.hls.subtitle;

import com.github.kokorin.jaffree.LogLevel;
import com.github.kokorin.jaffree.ffmpeg.FFmpeg;
import com.github.kokorin.jaffree.ffmpeg.FFmpegResult;
import com.github.kokorin.jaffree.ffmpeg.UrlInput;
import com.github.kokorin.jaffree.ffmpeg.UrlOutput;
import com.metopsis.api.exceptions.MetopsisIOException;
import com.metopsis.api.io.info.MediaInfo;
import com.metopsis.api.io.info.stream.SubtitleStream;
import com.metopsis.impl.command.ffmpeg.AbstractSubtitleCommand;
import com.metopsis.impl.command.ffmpeg.hls.config.HlsOutputConfig;
import lombok.NonNull;
import lombok.experimental.SuperBuilder;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Optional;
import java.util.Set;

@SuperBuilder
public class HlsSubtitleCommand extends AbstractSubtitleCommand<FFmpeg, FFmpegResult> {

    private final HlsOutputConfig outputConfig;

    @Override
    public FFmpeg createCommand() {

        final String subtitleOutputFile = String.format("%s%s", resolveOutputPath(), stream.getLanguage().toString().toLowerCase() + ".srt");

        return FFmpeg.atPath()
                .addInput(UrlInput.fromUrl(inputFile.toAbsolutePath().toString()))
                .setLogLevel(LogLevel.QUIET)
                .addArguments("-c:s", "webvtt")
                .addArguments("-map", String.format("0:%d", stream.getIndex()))
                .setOverwriteOutput(true)
                .addOutput(UrlOutput.toUrl(subtitleOutputFile));
    }

    @Override
    protected Path resolveOutputPath() {
        // Build the path using Path.resolve instead of FilenameUtils
        Path completeOutputPath = output
                .toAbsolutePath()
                .resolve(outputConfig.subtitleFolderName())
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

    @Override
    public FFmpegResult execute() {
        return Optional.ofNullable(commandInstance)
                .orElse(createCommand())
                .execute();
    }


    public static class Presets {

        private Presets() {}

        public static HlsSubtitleCommand vtt(@NonNull final SubtitleStream stream, @NonNull final MediaInfo sourceInput, @NonNull final HlsOutputConfig outputConfig) {

            return HlsSubtitleCommand.builder()
                    .stream(stream)
                    .supportedCodecs(Set.of("subrip","ssa","ass","mov_text"))
                    .inputFile(sourceInput.getFormat().getFilename())
                    .output(outputConfig.baseOutputPath())
                    .outputConfig(outputConfig)
                    .build();
        }

    }
}
