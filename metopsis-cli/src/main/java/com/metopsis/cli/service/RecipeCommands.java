package com.metopsis.cli.service;

import com.metopsis.cli.protocol.Cut;
import com.metopsis.cli.protocol.Settings;
import com.metopsis.core.FFmpegCommand;
import com.metopsis.core.MediaInfo;
import com.metopsis.core.Recipes;
import com.metopsis.core.VideoEncoder;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.Optional;

/** Turns the recipe that a person chose into a command for FFmpeg. */
final class RecipeCommands {

    /** Longer than any film. FFmpeg stops where the film ends. */
    private static final Duration UNTIL_THE_END = Duration.ofDays(365);

    private RecipeCommands() {}

    /** @throws IllegalArgumentException if the output can't have this name */
    static List<Path> filesOf(Settings settings, Path output) {
        return settings instanceof Settings.Pictures(int count, _)
                ? Recipes.thumbnailFiles(count, output) : List.of(output);
    }

    /**
     * @param media what is in each input
     * @param card empty for the processor
     * @throws IllegalArgumentException if that can't be made; the message says why
     */
    static FFmpegCommand of(Settings settings, List<MediaInfo> media, Path output, Optional<VideoEncoder> card) {
        MediaInfo film = media.getFirst();
        return switch (settings) {
            case Settings.Audio() -> Recipes.audioOnly(film, output);
            case Settings.OnePicture(var at, var maxWidth) -> onePicture(film, at, maxWidth, output);
            case Settings.Pictures(int count, var maxWidth) -> maxWidth
                    .map(width -> Recipes.thumbnails(film, count, Math.toIntExact(width), output))
                    .orElseGet(() -> Recipes.thumbnails(film, count, output));
            case Settings.Trim(Duration from, var to, Cut cut, _) ->
                    part(film, from, to.orElse(from.plus(UNTIL_THE_END)), cut, output, card);
            case Settings.Join _ -> card
                    .map(encoder -> Recipes.join(media, output, encoder))
                    .orElseGet(() -> Recipes.join(media, output));
            case Settings.Codecs _, Settings.Options _, Settings.Streaming _ ->
                    throw new IllegalArgumentException(settings + " isn't a recipe.");
        };
    }

    private static FFmpegCommand onePicture(
            MediaInfo film, Optional<Duration> at, Optional<Long> maxWidth, Path output) {
        if (maxWidth.isEmpty()) {
            return at.map(time -> Recipes.thumbnail(film, time, output))
                    .orElseGet(() -> Recipes.thumbnail(film, output));
        }
        int width = Math.toIntExact(maxWidth.get());
        return at.map(time -> Recipes.thumbnail(film, time, width, output))
                .orElseGet(() -> Recipes.smallThumbnail(film, width, output));
    }

    private static FFmpegCommand part(
            MediaInfo film, Duration from, Duration to, Cut cut, Path output, Optional<VideoEncoder> card) {
        return switch (cut) {
            case FAST -> Recipes.trimFast(film, from, to, output);
            case EXACT -> card
                    .map(encoder -> Recipes.trim(film, from, to, output, encoder))
                    .orElseGet(() -> Recipes.trim(film, from, to, output));
        };
    }
}
