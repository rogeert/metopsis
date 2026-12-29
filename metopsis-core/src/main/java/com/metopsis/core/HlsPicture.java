package com.metopsis.core;

import java.util.Arrays;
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

    /** The film as it is. It gets the name of the smallest size that holds it, or else that of the largest. */
    static HlsPicture copied(VideoStream film) {
        ShownSize shown = ShownSize.of(film);
        double longSide = Math.max(shown.width(), shown.height());
        double shortSide = Math.min(shown.width(), shown.height());
        HlsSize size = Arrays.stream(HlsSize.values()).sorted(Comparator.reverseOrder())
                .filter(each -> longSide <= each.longSide() && shortSide <= each.shortSide())
                .findFirst().orElse(HlsSize.P2160);
        return new HlsPicture(size, new Dimensions((int) Math.round(shown.width()), (int) Math.round(shown.height())));
    }

    private static Dimensions fit(double width, double height, HlsSize size) {
        double longSide = Math.max(width, height);
        double shortSide = Math.min(width, height);
        double scale = Math.min(size.longSide() / longSide, size.shortSide() / shortSide);
        return scale >= 1
                ? new Dimensions(ShownSize.evenDown(width), ShownSize.evenDown(height))
                : new Dimensions(ShownSize.even(width * scale), ShownSize.even(height * scale));
    }
}
