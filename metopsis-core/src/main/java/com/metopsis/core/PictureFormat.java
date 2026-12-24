package com.metopsis.core;

import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.function.UnaryOperator;

/** The pictures that {@link Recipes} can make. The ending of the file decides. */
enum PictureFormat {
    JPEG("mjpeg", "pc", output -> output.option(Flag.PICTURE_QUALITY.text(), PictureFormat.BEST_JPEG), ".jpg", ".jpeg"),
    PNG("png", null, output -> output.option(Flag.PIXEL_FORMAT.text(), PictureFormat.EIGHT_BITS), ".png"),
    WEBP("libwebp", "tv", UnaryOperator.identity(), ".webp");

    /** From 2 to 31; lower is better. */
    private static final String BEST_JPEG = "2";

    /** Otherwise a film with 10 bits gives a PNG with 16, which is large and not shown everywhere. */
    private static final String EIGHT_BITS = "rgb24";

    /** Those of HD and newer films. Older films have the same as pictures. */
    private static final Set<String> OTHER_MATRICES = Set.of("bt709", "bt2020nc", "bt2020c");

    private final String encoder;
    private final Optional<String> range;
    private final UnaryOperator<Output> settings;
    private final List<String> endings;

    /** @param range how it stores brightness, in FFmpeg's words; null if it has red, green and blue instead */
    PictureFormat(String encoder, String range, UnaryOperator<Output> settings, String... endings) {
        this.encoder = encoder;
        this.range = Optional.ofNullable(range);
        this.settings = settings;
        this.endings = List.of(endings);
    }

    /** @throws IllegalArgumentException if no picture has this ending */
    static PictureFormat of(Path target) {
        return Arrays.stream(values())
                .filter(format -> format.endings.stream().anyMatch(ending -> FileEnding.is(ending, target)))
                .findFirst()
                .orElseThrow(() -> FileEnding.unknown("a picture",
                        Arrays.stream(values()).flatMap(format -> format.endings.stream()).toList(), target));
    }

    /**
     * The filter that keeps the colours right, with a comma before it; empty if none is needed. Programs read all JPEG and
     * WebP files with the formula of old films (BT.601).
     */
    String matrixFor(VideoStream film) {
        boolean isOther = !HdrFormat.toSdr(film).isEmpty()
                || OTHER_MATRICES.contains(film.properties().getOrDefault(ProbeKey.COLOR_SPACE.text(), ""));
        return range.filter(used -> isOther)
                .map(used -> ",scale=out_color_matrix=bt601:out_range=" + used)
                .orElse("");
    }

    Output encode(Output output) {
        return settings.apply(output.videoEncoder(encoder));
    }
}
