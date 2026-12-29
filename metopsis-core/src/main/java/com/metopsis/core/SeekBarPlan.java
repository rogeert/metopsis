package com.metopsis.core;

import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.IntStream;

/**
 * What previews for a seek bar consist of.
 *
 * @param length of the film
 * @param width of one picture
 * @param height of one picture
 */
record SeekBarPlan(
        MediaInfo film, VideoStream video, Path folder, SeekBarPreviews.Settings settings, Duration length,
        Duration interval, int width, int height) {

    static final String WEB_VTT = "previews.vtt";

    private static final Pattern SHEET = Pattern.compile("sheet-\\d{3,}\\.jpg");
    private static final String SHEET_PATTERN = "sheet-%03d.jpg";

    /** What FFmpeg would replace with the number of a sheet, and how it takes the sign itself. */
    private static final String NUMBER_SIGN = "%";
    private static final String ESCAPED_NUMBER_SIGN = "%%";

    /** Pictures in one row of a sheet, and rows in a sheet. */
    private static final int MOST_IN_A_LINE = 10;
    private static final int MOST_IN_A_SHEET = MOST_IN_A_LINE * MOST_IN_A_LINE;

    /** How many a film should get, if the interval may be so. */
    private static final int USUAL_PICTURES = 100;
    private static final Duration LONGEST_USUAL_INTERVAL = Duration.ofSeconds(10);

    /** From 2 to 31; lower is better. Small pictures need no more. */
    private static final String JPEG_QUALITY = "5";
    private static final String KEY_FRAMES = "nokey";
    private static final long MILLIS_IN_SECOND = 1000;

    /** @throws IllegalArgumentException if there is no picture, or its size or length is unknown */
    static SeekBarPlan of(MediaInfo film, Path folder, SeekBarPreviews.Settings settings) {
        VideoStream video = Thumbnails.filmIn(film);
        Duration length = film.duration().filter(Duration::isPositive).orElseThrow(() -> new IllegalArgumentException(
                "The length of " + RecipeCommand.nameOf(film) + " is unknown, but previews need it."));
        ShownSize shown = ShownSize.of(video);
        double scale = Math.min(1, settings.maxWidth() / shown.width());
        return new SeekBarPlan(
                film, video, folder, settings, length, settings.interval().orElseGet(() -> usualInterval(length)),
                ShownSize.evenDown(shown.width() * scale), ShownSize.evenDown(shown.height() * scale));
    }

    private static Duration usualInterval(Duration length) {
        Duration rounded = Duration.ofSeconds(roundedUp(length.toMillis(), USUAL_PICTURES * MILLIS_IN_SECOND));
        return rounded.compareTo(LONGEST_USUAL_INTERVAL) > 0 ? LONGEST_USUAL_INTERVAL : rounded;
    }

    private static long roundedUp(long number, long divisor) {
        return Math.max(1, Math.ceilDiv(number, divisor));
    }

    int pictures() {
        return Math.toIntExact(roundedUp(length.toMillis(), interval.toMillis()));
    }

    private int sheetCount() {
        return Math.ceilDiv(pictures(), MOST_IN_A_SHEET);
    }

    private int columns() {
        return Math.min(MOST_IN_A_LINE, pictures());
    }

    private int rows() {
        return Math.min(MOST_IN_A_LINE, Math.ceilDiv(pictures(), MOST_IN_A_LINE));
    }

    /** All sheets that the run makes. */
    List<Path> sheets() {
        return IntStream.range(0, sheetCount()).mapToObj(SeekBarPlan::nameOf).map(folder::resolve).toList();
    }

    private static String nameOf(int sheet) {
        return String.format(Locale.ROOT, SHEET_PATTERN, sheet + 1);
    }

    static boolean isSheet(String name) {
        return SHEET.matcher(name).matches();
    }

    FFmpegCommand command() {
        Input input = settings.exact() ? film.input() : film.input().option(Flag.SKIP_FRAMES.text(), KEY_FRAMES);
        String names = Arguments.portableFile(folder).replace(NUMBER_SIGN, ESCAPED_NUMBER_SIGN) + "/" + SHEET_PATTERN;
        Output output = Output.of(names)
                .map(video)
                .option(Flag.VIDEO_FILTER.text(), filters())
                .option(Flag.VIDEO_FRAMES.text(), String.valueOf(sheetCount()))
                .option(Flag.PICTURE_QUALITY.text(), JPEG_QUALITY);
        return FFmpegCommand.of(input, output);
    }

    /** The last picture is repeated until the sheet is full: how many there are is only known from the length. */
    private String filters() {
        return "fps=" + MILLIS_IN_SECOND + "/" + interval.toMillis() + ":start_time=0:eof_action=pass"
                + ",scale=" + width + ":" + height + ",setsar=1" + PictureFormat.JPEG.colourFilters(video)
                + ",tpad=stop=-1:stop_mode=clone,tile=" + columns() + "x" + rows();
    }

    String webVtt() {
        return IntStream.range(0, pictures()).mapToObj(this::cue)
                .collect(Collectors.joining("\n\n", "WEBVTT\n\n", "\n"));
    }

    private String cue(int picture) {
        Duration start = interval.multipliedBy(picture);
        Duration end = picture == pictures() - 1 ? length : start.plus(interval);
        int place = picture % MOST_IN_A_SHEET;
        return timeOf(start) + " --> " + timeOf(end) + "\n" + nameOf(picture / MOST_IN_A_SHEET) + "#xywh="
                + place % MOST_IN_A_LINE * width + "," + place / MOST_IN_A_LINE * height + "," + width + "," + height;
    }

    private static String timeOf(Duration time) {
        return String.format(Locale.ROOT, "%02d:%02d:%02d.%03d",
                time.toHours(), time.toMinutesPart(), time.toSecondsPart(), time.toMillisPart());
    }
}
