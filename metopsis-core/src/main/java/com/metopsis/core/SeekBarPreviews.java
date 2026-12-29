package com.metopsis.core;

import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/**
 * Small pictures of a film that a player shows above its seek bar: a folder with sheets of up to 100 pictures each, and
 * a WebVTT file that says which part of which sheet belongs to which time. Players such as Video.js, Shaka and JW
 * Player can use it, some with a plugin.
 *
 * <pre>{@code
 * MediaInfo film = ffmpeg.probe(Path.of("holiday.mkv"));
 * SeekBarPreviews previews = SeekBarPreviews.of(film, Path.of("holiday-previews"));
 * ffmpeg.run(previews);
 * }</pre>
 *
 * <p>Run it like a command: with {@link FFmpeg#run(FFmpegTask)} or {@link FFmpeg#start(FFmpegTask)}. The {@link
 * #webVtt()} file is written last, so if it is there, everything is complete. A run that is stopped doesn't write it.
 *
 * <p>The folder is one of its own, not inside an {@link HlsPackage}. It may be missing, but not the folder around it.
 *
 * <p>Previews are immutable: every method returns new ones.
 */
public final class SeekBarPreviews implements FFmpegTask {

    private static final Duration SHORTEST_INTERVAL = Duration.ofSeconds(1);
    private static final Duration LONGEST_INTERVAL = Duration.ofSeconds(60);
    private static final int SMALLEST_WIDTH = 16;
    private static final int LARGEST_WIDTH = 320;
    private static final int USUAL_WIDTH = 160;

    private final MediaInfo film;
    private final Path folder;
    private final Settings settings;

    /**
     * What can be chosen.
     *
     * @param interval empty for one that fits the film
     */
    record Settings(
            Optional<Duration> interval, int maxWidth, boolean exact, boolean overwrites, boolean deletesOnFailure) {}

    private SeekBarPreviews(MediaInfo film, Path folder, Settings settings) {
        this.film = film;
        this.folder = folder;
        this.settings = settings;
    }

    /**
     * Previews of a film, 160 pixels wide. There is one every 1 to 10 seconds, so that most films get about 100.
     *
     * @param film what {@link FFmpeg#probe(Path)} says about it
     * @param folder where to make them
     * @throws IllegalArgumentException if there is no picture, or its size or length is unknown
     */
    public static SeekBarPreviews of(MediaInfo film, Path folder) {
        Objects.requireNonNull(folder, "folder");
        SeekBarPreviews previews = new SeekBarPreviews(
                film, folder, new Settings(Optional.empty(), USUAL_WIDTH, false, false, false));
        previews.plan();
        return previews;
    }

    /**
     * Sets the time from one picture to the next.
     *
     * @param interval from 1 to 60 seconds, in steps of a millisecond
     */
    public SeekBarPreviews interval(Duration interval) {
        if (interval.compareTo(SHORTEST_INTERVAL) < 0 || interval.compareTo(LONGEST_INTERVAL) > 0) {
            throw new IllegalArgumentException(
                    "The interval goes from 1 to 60 seconds, but is " + Arguments.seconds(interval) + ".");
        }
        return with(new Settings(
                Optional.of(Duration.ofMillis(interval.toMillis())), settings.maxWidth, settings.exact,
                settings.overwrites, settings.deletesOnFailure));
    }

    /**
     * Sets the largest width of a picture. A smaller film isn't made larger.
     *
     * @param pixels from 16 to 320. Without this, it is 160
     */
    public SeekBarPreviews maxWidth(int pixels) {
        Arguments.requireWithin(SMALLEST_WIDTH, LARGEST_WIDTH, pixels, "The width");
        return with(new Settings(
                settings.interval, pixels, settings.exact, settings.overwrites, settings.deletesOnFailure));
    }

    /**
     * Reads every picture of the film, so that each preview is from its own time. Without this, only the key frames are
     * read. That is many times faster, but a preview can show a moment some seconds away. Films with few key frames
     * need this, such as recordings of a screen: otherwise many previews are the same.
     */
    public SeekBarPreviews exact() {
        return with(new Settings(
                settings.interval, settings.maxWidth, true, settings.overwrites, settings.deletesOnFailure));
    }

    /**
     * Deletes earlier previews in the folder at the start of the run. They are gone even if the run then fails. If the
     * folder has anything else in it, the run fails and nothing is deleted.
     */
    public SeekBarPreviews overwrite() {
        return with(new Settings(
                settings.interval, settings.maxWidth, settings.exact, true, settings.deletesOnFailure));
    }

    @Override
    public SeekBarPreviews deleteOutputOnFailure() {
        return with(new Settings(settings.interval, settings.maxWidth, settings.exact, settings.overwrites, true));
    }

    @Override
    public List<String> arguments() {
        return plan().command().arguments();
    }

    /** The file whose address players need, {@code previews.vtt}. The sheets must stay next to it. */
    public Path webVtt() {
        return folder.resolve(SeekBarPlan.WEB_VTT);
    }

    SeekBarPlan plan() {
        return SeekBarPlan.of(film, folder, settings);
    }

    private SeekBarPreviews with(Settings changed) {
        return new SeekBarPreviews(film, folder, changed);
    }

    /** Whether both make the same. */
    @Override
    public boolean equals(Object other) {
        return other instanceof SeekBarPreviews previews && film.equals(previews.film) && folder.equals(previews.folder)
                && settings.equals(previews.settings);
    }

    @Override
    public int hashCode() {
        return Objects.hash(film, folder, settings);
    }
}
