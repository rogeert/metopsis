package com.metopsis.cli.menu;

import com.metopsis.cli.protocol.Picture;
import com.metopsis.cli.protocol.PictureSize;
import com.metopsis.cli.protocol.Quality;
import com.metopsis.cli.protocol.Settings;
import com.metopsis.cli.protocol.Sound;
import java.util.Arrays;
import java.util.List;
import java.util.function.Predicate;

/** What people want from a conversion, without knowing codecs. */
enum Goal {
    EVERYWHERE(
            "Play everywhere", "TVs, browsers and phones", ".mp4",
            codecs(Picture.H264, PictureSize.ORIGINAL, Sound.AAC), Picked::isFilm),
    SMALLER(
            "Make it smaller", "usually smaller, slow; needs a newer player", ".mp4",
            codecs(Picture.H265, PictureSize.ORIGINAL, Sound.AAC), Picked::isFilm),
    PHONE(
            "For a phone", "at most 720 lines, small file", "-phone.mp4",
            codecs(Picture.H264, PictureSize.PHONE, Sound.AAC), Picked::isFilm),
    STREAMING(
            "For streaming (HLS)", "a folder for a website, in several sizes", "-stream",
            new Settings.Streaming(), Picked::isFilm),
    FORMAT(
            "Change the format only", "very fast, no loss of quality", ".mkv",
            codecs(Picture.COPY, PictureSize.ORIGINAL, Sound.COPY), Picked::isFilm),
    SOUND_EVERYWHERE(
            "Play everywhere", "phones, browsers and players", ".m4a",
            codecs(Picture.NONE, PictureSize.ORIGINAL, Sound.AAC), input -> !input.isFilm() && input.hasSound()),
    SOUND_LOSSLESS(
            "Keep every detail", "FLAC, larger file", ".mka",
            codecs(Picture.NONE, PictureSize.ORIGINAL, Sound.FLAC), input -> !input.isFilm() && input.hasSound());

    private final String title;
    private final String description;
    private final String ending;
    private final Settings settings;
    private final Predicate<Picked> fits;

    Goal(String title, String description, String ending, Settings settings, Predicate<Picked> fits) {
        this.title = title;
        this.description = description;
        this.ending = ending;
        this.settings = settings;
        this.fits = fits;
    }

    private static Settings.Codecs codecs(Picture picture, PictureSize size, Sound sound) {
        return new Settings.Codecs(picture, Quality.NORMAL, size, sound);
    }

    /** The goals that make sense for all of these inputs. */
    static List<Goal> fitting(List<Picked> inputs) {
        return Arrays.stream(values()).filter(goal -> inputs.stream().allMatch(goal.fits)).toList();
    }

    /** Whether it makes the film smaller or lets it play elsewhere. The recipes stand between these and the others. */
    boolean isUsual() {
        return this != STREAMING && this != FORMAT;
    }

    String title() {
        return title;
    }

    String description() {
        return description;
    }

    String ending() {
        return ending;
    }

    Settings settings() {
        return settings;
    }

    /** Whether the colours of an HDR film are converted, because the result is for ordinary screens. */
    boolean convertsHdr() {
        return settings instanceof Settings.Codecs codecs ? codecs.picture() == Picture.H264 : makesFolder();
    }

    /** Whether the result is a folder, not a file. */
    boolean makesFolder() {
        return settings instanceof Settings.Streaming;
    }
}
