package com.metopsis.core;

import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.function.UnaryOperator;

/** The pictures that {@link Recipes} can make. The ending of the file decides. */
enum PictureFormat {
    JPEG("mjpeg", Stored.IN_FULL_RANGE, output -> output.option(Flag.PICTURE_QUALITY.text(), PictureFormat.BEST_JPEG),
            ".jpg", ".jpeg"),
    PNG("png", Stored.AS_RGB, output -> output.option(Flag.PIXEL_FORMAT.text(), PictureFormat.EIGHT_BITS), ".png"),
    WEBP("libwebp", Stored.IN_FILM_RANGE, UnaryOperator.identity(), ".webp");

    /** From 2 to 31; lower is better. */
    private static final String BEST_JPEG = "2";

    /** Otherwise a film with 10 bits gives a PNG with 16, which is large and not shown everywhere. */
    private static final String EIGHT_BITS = "rgb24";

    /** The formulas of HD and newer films, and what the scale filter calls them. Old films have that of pictures. */
    private static final Map<String, String> OTHER_MATRICES =
            Map.of("bt709", "bt709", "bt2020nc", "bt2020", "bt2020c", "bt2020");

    private final String encoder;
    private final Stored colours;
    private final UnaryOperator<Output> settings;
    private final List<String> endings;

    /** How a file stores colours. Programs read those that aren't RGB with the formula of old films (BT.601). */
    private enum Stored {
        AS_RGB(""),
        IN_FULL_RANGE("pc,format=yuvj420p"),
        IN_FILM_RANGE("tv,format=yuv420p");

        private final String range;

        Stored(String range) {
            this.range = range;
        }
    }

    PictureFormat(String encoder, Stored colours, UnaryOperator<Output> settings, String... endings) {
        this.encoder = encoder;
        this.colours = colours;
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

    /** The filters that keep the colours of a film right, with a comma before them; empty if none are needed. */
    String colourFilters(VideoStream film) {
        String toRgb = HdrFormat.toRgb(film);
        String matrix = OTHER_MATRICES.get(film.properties().getOrDefault(ProbeKey.COLOR_SPACE.text(), ""));
        if (colours == Stored.AS_RGB || (toRgb.isEmpty() && matrix == null)) {
            return toRgb;
        }
        String from = toRgb.isEmpty() ? "in_color_matrix=" + matrix + ":" : "";
        return toRgb + ",scale=" + from + "out_color_matrix=bt601:flags=accurate_rnd+full_chroma_int:out_range="
                + colours.range;
    }

    Output encode(Output output) {
        return settings.apply(output.videoEncoder(encoder));
    }
}
