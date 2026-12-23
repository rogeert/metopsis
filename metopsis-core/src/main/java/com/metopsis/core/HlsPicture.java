package com.metopsis.core;

import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * One picture size of an HLS package, worked out for a certain film.
 *
 * @param size where it comes from
 * @param dimensions what is really made
 */
record HlsPicture(HlsSize size, Dimensions dimensions) {

    /**
     * Width and height in square pixels.
     */
    record Dimensions(int width, int height) {}

    /** What is made of the wanted sizes, the largest first. Never larger than the film, and none twice. */
    static List<HlsPicture> of(VideoStream film, Set<HlsSize> sizes) {
        ShownSize shown = ShownSize.of(film);

        // A smaller size replaces a larger one that gives the same.
        Map<Dimensions, HlsSize> pictures = new LinkedHashMap<>();
        sizes.stream().sorted(Comparator.naturalOrder())
                .forEach(size -> pictures.put(fit(shown.width(), shown.height(), size), size));
        return pictures.entrySet().stream().map(entry -> new HlsPicture(entry.getValue(), entry.getKey())).toList();
    }

    private static Dimensions fit(double width, double height, HlsSize size) {
        double longSide = Math.max(width, height);
        double shortSide = Math.min(width, height);
        double scale = Math.min(size.longSide() / longSide, size.shortSide() / shortSide);
        return scale >= 1
                ? new Dimensions(evenDown(width), evenDown(height))
                : new Dimensions(even(width * scale), even(height * scale));
    }

    /** H.264 needs even numbers. */
    private static int even(double pixels) {
        return Math.max(2, 2 * Math.toIntExact(Math.round(pixels / 2)));
    }

    /** Doesn't round up, because the picture must not be larger than the film. */
    private static int evenDown(double pixels) {
        return Math.max(2, 2 * (int) (pixels / 2));
    }
}
