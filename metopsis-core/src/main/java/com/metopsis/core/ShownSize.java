package com.metopsis.core;

/**
 * The size of a film as players show it: turned, and in square pixels.
 */
record ShownSize(double width, double height) {

    private static final String PIXEL_SHAPE = "sample_aspect_ratio";
    private static final String RATIO_SEPARATOR = ":";

    /** @throws IllegalArgumentException if the size is unknown */
    static ShownSize of(VideoStream film) {
        if (film.width() <= 0 || film.height() <= 0) {
            throw new IllegalArgumentException("ffprobe found no width and height for the video, stream "
                    + film.index() + ". The file may be damaged or incomplete.");
        }
        double width = film.width() * pixelShape(film);
        double height = film.height();
        return isTurned(film) ? new ShownSize(height, width) : new ShownSize(width, height);
    }

    /** Whether FFmpeg gives this size by itself. It turns a film, but keeps the shape of its pixels. */
    static boolean isGivenByFFmpeg(VideoStream film) {
        return pixelShape(film) == 1;
    }

    private static boolean isTurned(VideoStream film) {
        return film.rotation() == Rotation.CLOCKWISE_90 || film.rotation() == Rotation.CLOCKWISE_270;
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

    /** H.264 needs even numbers. */
    static int even(double pixels) {
        return Math.max(2, 2 * Math.toIntExact(Math.round(pixels / 2)));
    }

    /** Doesn't round up, so that a picture doesn't get larger than the film. */
    static int evenDown(double pixels) {
        return Math.max(2, 2 * (int) (pixels / 2));
    }
}
