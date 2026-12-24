package com.metopsis.core;

import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.regex.Pattern;

/**
 * A change of the picture, for {@link Output#videoFilter(VideoFilter)}.
 *
 * <pre>{@code
 * Output.of(Path.of("small.mp4"))
 *         .videoCodec(VideoCodec.H264)
 *         .videoFilter(VideoFilter.deinterlace())
 *         .videoFilter(VideoFilter.maxSize(1280, 720))
 *         .videoFilter(VideoFilter.logo(Path.of("logo.png"), Corner.TOP_RIGHT, 20));
 * }</pre>
 *
 * <p>Sizes and positions are in pixels of the picture as it is shown, after FFmpeg has turned an upright film.
 */
public final class VideoFilter {

    /** Passes everything on. */
    private static final String NOTHING = "null";

    private static final String SQUARE_PIXELS = "setsar=1";
    private static final double HIGHEST_CONTRAST = 2;
    private static final double HIGHEST_SATURATION = 3;

    /** What a filter would read as the end of an option, or leave out there. */
    private static final Pattern SPECIAL_IN_OPTION = Pattern.compile("[\\\\':\\s]");

    /** What FFmpeg would read as the end of a filter, or leave out there. */
    private static final Pattern SPECIAL_IN_CHAIN = Pattern.compile("[\\\\'\\[\\],;\\s]");

    private static final String WITH_BACKSLASH = "\\\\$0";

    /** Between them goes a number that is different for each filter of an output. */
    private final List<String> parts;

    private VideoFilter(String... parts) {
        this.parts = List.of(parts);
    }

    /** As {@link Output#maxPictureSize(int, int)}. */
    public static VideoFilter maxSize(int longSide, int shortSide) {
        return new VideoFilter(PictureBox.of(longSide, shortSide).filter());
    }

    /** Gives the picture exactly this size, also if that changes its shape. */
    public static VideoFilter stretch(int width, int height) {
        return new VideoFilter("scale=" + size(width, height) + "," + SQUARE_PIXELS);
    }

    /** Gives the picture exactly this size. It keeps its shape, with black bars around it where needed. */
    public static VideoFilter letterbox(int width, int height) {
        String size = size(width, height);
        return new VideoFilter("scale='max(2,2*trunc(min(" + width + "," + height + "*dar)/2))':'max(2,2*trunc(min("
                + height + "," + width + "/dar)/2))'," + SQUARE_PIXELS + ",pad=" + size + ":-1:-1");
    }

    /** Keeps the middle of the picture in this size. FFmpeg fails if the picture is smaller. */
    public static VideoFilter crop(int width, int height) {
        return new VideoFilter("crop=" + size(width, height));
    }

    /** Keeps this part of the picture, counted from its upper left corner. FFmpeg fails if it isn't all in there. */
    public static VideoFilter crop(int width, int height, int left, int top) {
        Arguments.requireAtLeast(0, left, "The distance from the left");
        Arguments.requireAtLeast(0, top, "The distance from the top");
        return new VideoFilter("crop=" + size(width, height) + ":" + left + ":" + top);
    }

    /**
     * Turns the picture. Not needed for the films of phones, which FFmpeg turns by itself.
     *
     * @throws IllegalArgumentException for {@link Rotation#OTHER}
     */
    public static VideoFilter turn(Rotation rotation) {
        return new VideoFilter(switch (rotation) {
            case NONE -> NOTHING;
            case CLOCKWISE_90 -> "transpose=clock";
            case CLOCKWISE_180 -> "hflip,vflip";
            case CLOCKWISE_270 -> "transpose=cclock";
            case OTHER -> throw new IllegalArgumentException("Only quarter turns are possible.");
        });
    }

    /** Swaps left and right. */
    public static VideoFilter mirror() {
        return new VideoFilter("hflip");
    }

    /** Removes the comb-like edges of old TV recordings and DVDs. Pictures without them stay as they are. */
    public static VideoFilter deinterlace() {
        return new VideoFilter("bwdif=mode=send_frame:deint=interlaced");
    }

    /** Removes noise. That also makes the file smaller. */
    public static VideoFilter denoise(FilterStrength strength) {
        return new VideoFilter("hqdn3d=" + strength.denoising());
    }

    /** Makes edges clearer. */
    public static VideoFilter sharpen(FilterStrength strength) {
        return new VideoFilter("unsharp=luma_amount=" + strength.sharpening());
    }

    /**
     * Makes everything brighter or darker. The result has 8 bits.
     *
     * @param change from -1 (very dark) to 1 (very bright); 0 changes nothing
     */
    public static VideoFilter brightness(double change) {
        return new VideoFilter("eq=brightness=" + within(-1, 1, change, "The brightness"));
    }

    /**
     * Changes the difference between dark and bright. The result has 8 bits.
     *
     * @param factor from 0 (all grey) to 2; 1 changes nothing
     */
    public static VideoFilter contrast(double factor) {
        return new VideoFilter("eq=contrast=" + within(0, HIGHEST_CONTRAST, factor, "The contrast"));
    }

    /**
     * Makes colours stronger or weaker. The result has 8 bits.
     *
     * @param factor from 0 (black and white) to 3; 1 changes nothing
     */
    public static VideoFilter saturation(double factor) {
        return new VideoFilter("eq=saturation=" + within(0, HIGHEST_SATURATION, factor, "The saturation"));
    }

    /** Starts with black. */
    public static VideoFilter fadeIn(Duration length) {
        return new VideoFilter("fade=in:st=0:d=" + Arguments.positiveSeconds(length, "The length of the fade"));
    }

    /** Gets black from this time of the result on, and stays so. */
    public static VideoFilter fadeOut(Duration start, Duration length) {
        if (start.isNegative()) {
            throw new IllegalArgumentException("A fade can't start before the film, but starts at " + start + ".");
        }
        return new VideoFilter("fade=out:st=" + Arguments.seconds(start) + ":d="
                + Arguments.positiveSeconds(length, "The length of the fade"));
    }

    /**
     * Puts a picture on the film, in its own size. PNG files can be transparent.
     *
     * @param distance from the two edges
     */
    public static VideoFilter logo(Path picture, Corner corner, int distance) {
        Arguments.requireAtLeast(0, distance, "The distance from the edges");
        return new VideoFilter(
                NOTHING + "[film", "];movie=filename=" + file(picture) + "[logo", "];[film", "][logo",
                "]overlay=" + corner.position(distance) + ":format=auto");
    }

    /**
     * Writes subtitles into the picture, so that every player shows them and nobody can turn them off. Only for
     * subtitles that are text, such as {@code .srt} and {@code .ass} files.
     *
     * <p>Their times count from the start of the result. If {@link Input#startAt(Duration)} skips a part, they come too
     * late. Needs an FFmpeg with libass, which most have.
     */
    public static VideoFilter burnIn(Path subtitles) {
        return new VideoFilter("subtitles=filename=" + file(subtitles));
    }

    /**
     * As {@link #burnIn(Path)}, but with subtitles that are in a film.
     *
     * @param track the position among the subtitle tracks, counted from 0
     */
    public static VideoFilter burnIn(Path film, int track) {
        return new VideoFilter(burnIn(film) + ":si=" + Arguments.requireAtLeast(0, track, "The track"));
    }

    /**
     * Converts the colours of an HDR film for ordinary screens, as {@link Recipes} and {@link HlsPackage} do by
     * themselves. The result has 8 bits. Any other film stays as it is.
     *
     * <p>This is slow, so make the picture smaller before it, not after. Width and height must be even. What adds or
     * changes colours comes after it, such as {@link #logo}, {@link #burnIn(Path)} and {@link #brightness}. Needs an
     * FFmpeg with zimg, which most have.
     *
     * <p>Dolby Vision without a picture for other screens can't be converted. It stays as it is, with a warning in the
     * log.
     *
     * @param film from {@link FFmpeg#probe(Path)}
     */
    public static VideoFilter hdrToSdr(VideoStream film) {
        HdrFormat.warnAbout(film);
        return new VideoFilter(HdrFormat.sdrFilter(film).orElse(NOTHING));
    }

    /**
     * Any other filter, or several with commas between them, as FFmpeg takes them after {@code -vf}.
     *
     * @param filter such as {@code vignette=PI/4}
     */
    public static VideoFilter of(String filter) {
        return new VideoFilter(Arguments.requireText(filter, "The filter"));
    }

    /** This filter after others; empty for none. */
    String after(String others) {
        // Unique, because the text gets longer with each filter.
        String filter = String.join(Integer.toString(others.length()), parts);
        return others.isEmpty() ? filter : others + "," + filter;
    }

    @Override
    public boolean equals(Object other) {
        return other instanceof VideoFilter filter && parts.equals(filter.parts);
    }

    @Override
    public int hashCode() {
        return parts.hashCode();
    }

    /** As FFmpeg takes it after {@code -vf}. */
    @Override
    public String toString() {
        return after("");
    }

    private static String size(int width, int height) {
        return side(width, "The width") + ":" + side(height, "The height");
    }

    /** Most encoders need even sides. */
    private static int side(int side, String what) {
        if (Arguments.requireAtLeast(PictureBox.SMALLEST_SIDE, side, what) % 2 != 0) {
            throw new IllegalArgumentException(what + " must be even, but is " + side + ".");
        }
        return side;
    }

    private static double within(double lowest, double highest, double value, String what) {
        if (!(value >= lowest && value <= highest)) {
            throw new IllegalArgumentException(
                    what + " goes from " + lowest + " to " + highest + ", but is " + value + ".");
        }
        return value;
    }

    /** FFmpeg reads the text twice: first it looks for the end of the filter, then for that of the option. */
    private static String file(Path file) {
        String option = SPECIAL_IN_OPTION.matcher(Arguments.portableFile(file)).replaceAll(WITH_BACKSLASH);
        return SPECIAL_IN_CHAIN.matcher(option).replaceAll(WITH_BACKSLASH);
    }
}
