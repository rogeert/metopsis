package com.metopsis.core;

import java.util.Arrays;
import java.util.Optional;
import java.util.Set;

/** Whether the picture of a film can go into an HLS package as it is. */
final class HlsCopying {

    private static final String FULL_RANGE = "yuvj420p";

    /** 8 bits with a quarter of the colours, which all devices play. The second has the full range of a photo. */
    private static final Set<String> PIXELS = Set.of(PixelFormat.YUV420P.ffmpegName(), FULL_RANGE);

    /** How ffprobe names films whose pictures have all their lines at once. */
    private static final Set<String> WHOLE_PICTURES = Set.of("progressive", "unknown");

    private HlsCopying() {}

    /** @throws IllegalArgumentException if it can't, with the reason */
    static void check(VideoStream film) {
        ShownSize.of(film);
        if (formatOf(film).isEmpty()) {
            throw refused("it is in " + film.codecName().orElse("an unknown codec") + ", not in H264, H265 or AV1");
        }
        if (film.pixelFormatName().filter(PIXELS::contains).isEmpty()) {
            throw refused("its pixels are " + film.pixelFormatName().orElse("unknown") + ", not yuv420p");
        }
        if (film.isHdr()) {
            throw refused("it is in HDR");
        }
        if (film.rotation() != Rotation.NONE) {
            throw refused("it has to be turned");
        }
        if (!WHOLE_PICTURES.contains(film.properties().getOrDefault(ProbeKey.FIELD_ORDER.text(), "unknown"))) {
            throw refused("it is interlaced");
        }
    }

    static Optional<HlsVideoFormat> formatOf(VideoStream film) {
        return Arrays.stream(HlsVideoFormat.values()).filter(format -> film.hasCodec(format.codec())).findFirst();
    }

    private static IllegalArgumentException refused(String reason) {
        return new IllegalArgumentException("The picture of this film can't be copied into an HLS package: " + reason
                + ". Leave out copyVideo() to encode it.");
    }
}
