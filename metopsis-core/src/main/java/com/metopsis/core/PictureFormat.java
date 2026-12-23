package com.metopsis.core;

import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;
import java.util.function.UnaryOperator;

/** The pictures that {@link Recipes} can make. The ending of the file decides. */
enum PictureFormat {
    JPEG("mjpeg", output -> output.option(Flag.PICTURE_QUALITY.text(), PictureFormat.BEST_JPEG), ".jpg", ".jpeg"),
    PNG("png", output -> output.option(Flag.PIXEL_FORMAT.text(), PictureFormat.EIGHT_BITS), ".png"),
    WEBP("libwebp", UnaryOperator.identity(), ".webp");

    /** From 2 to 31; lower is better. */
    private static final String BEST_JPEG = "2";

    /** Otherwise a film with 10 bits gives a PNG with 16, which is large and not shown everywhere. */
    private static final String EIGHT_BITS = "rgb24";

    private final String encoder;
    private final UnaryOperator<Output> settings;
    private final List<String> endings;

    PictureFormat(String encoder, UnaryOperator<Output> settings, String... endings) {
        this.encoder = encoder;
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

    Output encode(Output output) {
        return settings.apply(output.videoEncoder(encoder));
    }
}
