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

    private static final String PIXEL_SHAPE = "sample_aspect_ratio";
    private static final String RATIO_SEPARATOR = ":";

    /**
     * Width and height in square pixels.
     */
    record Dimensions(int width, int height) {}

    /** What is made of the wanted sizes, the largest first. Never larger than the film, and none twice. */
    static List<HlsPicture> of(VideoStream film, Set<HlsSize> sizes) {
        double width = film.width() * pixelShape(film);
        double height = film.height();
        boolean isTurned = film.rotation() == Rotation.CLOCKWISE_90 || film.rotation() == Rotation.CLOCKWISE_270;
        double shownWidth = isTurned ? height : width;
        double shownHeight = isTurned ? width : height;

        // A smaller size replaces a larger one that gives the same.
        Map<Dimensions, HlsSize> pictures = new LinkedHashMap<>();
        sizes.stream().sorted(Comparator.naturalOrder())
                .forEach(size -> pictures.put(fit(shownWidth, shownHeight, size), size));
        return pictures.entrySet().stream().map(entry -> new HlsPicture(entry.getValue(), entry.getKey())).toList();
    }

    /** How wide one pixel is compared to its height. */
    private static double pixelShape(VideoStream film) {
        String[] ratio = film.properties().getOrDefault(PIXEL_SHAPE, "").split(RATIO_SEPARATOR);
        if (ratio.length != 2) {
            return 1;
        }
        double shape = Double.parseDouble(ratio[0]) / Double.parseDouble(ratio[1]);
        // ffprobe writes 0:1 if it doesn't know.
        return Double.isFinite(shape) && shape > 0 ? shape : 1;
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
