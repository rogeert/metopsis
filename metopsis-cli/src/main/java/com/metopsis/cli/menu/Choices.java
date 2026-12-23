package com.metopsis.cli.menu;

import com.metopsis.cli.protocol.Cut;
import com.metopsis.cli.protocol.EncodeOn;
import com.metopsis.cli.protocol.Locations;
import com.metopsis.cli.protocol.Picture;
import com.metopsis.cli.protocol.PictureSize;
import com.metopsis.cli.protocol.Quality;
import com.metopsis.cli.protocol.Settings;
import com.metopsis.cli.protocol.Sound;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/** Which pictures and sounds can be chosen together, and what they are called. */
final class Choices {

    private static final String FILM_ENDING = ".mp4";
    private static final String SOUND_ENDING = ".m4a";

    /** What files with these endings can hold. All others can hold everything that is offered. */
    private static final Map<String, List<Sound>> SOUNDS = Map.of(
            ".mp4", List.of(Sound.AAC, Sound.OPUS, Sound.COPY, Sound.NONE),
            ".mov", List.of(Sound.AAC, Sound.COPY, Sound.NONE),
            ".m4a", List.of(Sound.AAC, Sound.COPY));
    private static final List<Sound> ALL_SOUNDS =
            List.of(Sound.AAC, Sound.OPUS, Sound.FLAC, Sound.COPY, Sound.NONE);

    /** What the library can encode a part to. */
    private static final Set<String> FILM_PART_ENDINGS = Set.of(".mp4", ".m4v", ".mov", ".mkv");
    private static final Set<String> SOUND_PART_ENDINGS = Set.of(".m4a", ".mp3", ".opus", ".flac", ".wav");

    private Choices() {}

    static List<Picture> pictures(List<Picked> inputs) {
        if (inputs.stream().noneMatch(Picked::isFilm)) {
            return List.of(Picture.NONE);
        }
        boolean allHaveSound = inputs.stream().allMatch(Picked::hasSound);
        return allHaveSound
                ? List.of(Picture.H264, Picture.H265, Picture.COPY, Picture.NONE)
                : List.of(Picture.H264, Picture.H265, Picture.COPY);
    }

    static List<Sound> sounds(List<Picked> inputs, Picture picture, String fileName) {
        if (inputs.stream().noneMatch(Picked::hasSound)) {
            return List.of(Sound.NONE);
        }
        String lower = fileName.toLowerCase(Locale.ROOT);
        String ending = lower.substring(Math.max(0, lower.lastIndexOf('.')));
        return SOUNDS.getOrDefault(ending, ALL_SOUNDS).stream()
                .filter(sound -> picture != Picture.NONE || sound != Sound.NONE)
                .toList();
    }

    /** The ending for a new file, unless the user names another one. */
    static String usualEnding(Picture picture) {
        return picture == Picture.NONE ? SOUND_ENDING : FILM_ENDING;
    }

    /** The ending of an exact part: that of its input if it can be written, otherwise the usual one. */
    static String endingOfPart(Picked input) {
        Set<String> possible = input.isFilm() ? FILM_PART_ENDINGS : SOUND_PART_ENDINGS;
        return Locations.endingOf(Locations.nameOf(input.location()))
                .map(ending -> ending.toLowerCase(Locale.ROOT))
                .filter(possible::contains)
                .orElse(input.isFilm() ? FILM_ENDING : SOUND_ENDING);
    }

    static String describe(Cut cut) {
        return switch (cut) {
            case EXACT -> "Exact, takes longer";
            case FAST -> "Very fast, starts earlier";
        };
    }

    static String describe(Picture picture) {
        return switch (picture) {
            case H264 -> "H.264, plays everywhere";
            case H265 -> "H.265, smaller but slower";
            case COPY -> "Copy, no change";
            case NONE -> "No picture";
        };
    }

    static String describe(Quality quality) {
        return switch (quality) {
            case HIGH -> "High, larger file";
            case NORMAL -> "Normal";
            case SMALL -> "Small, smaller file";
        };
    }

    static String describe(EncodeOn encodeOn) {
        return switch (encodeOn) {
            case PROCESSOR -> "Processor, smaller file";
            case GRAPHICS_CARD -> "Graphics card, faster";
        };
    }

    static String describe(Sound sound) {
        return switch (sound) {
            case AAC -> "AAC, plays everywhere";
            case OPUS -> "Opus, for newer players";
            case FLAC -> "FLAC, no loss, larger";
            case COPY -> "Copy, no change";
            case NONE -> "No sound";
        };
    }

    /** The settings of a job in a few words, such as {@code H.264, normal quality; AAC}. */
    static String describe(Settings settings) {
        return switch (settings) {
            case Settings.Streaming _ -> "Streaming (HLS), a folder in several sizes" + onCard(settings);
            case Settings.Options options -> "FFmpeg options: " + OptionLine.join(options.arguments());
            case Settings.Audio _ -> "Only the sound";
            case Settings.OnePicture(var at, var maxWidth) -> "One picture"
                    + at.map(time -> " at " + Texts.position(time)).orElse("") + describeWidth(maxWidth);
            case Settings.Pictures(int count, var maxWidth) -> count + (count == 1 ? " picture" : " pictures")
                    + describeWidth(maxWidth);
            case Settings.Trim(var from, var to, var cut, _) -> "Part from " + Texts.position(from) + " to "
                    + to.map(Texts::position).orElse("the end") + (cut == Cut.FAST ? ", very fast" : ", exact")
                    + onCard(settings);
            case Settings.Join _ -> "Joined into one film" + onCard(settings);
            case Settings.Codecs codecs -> firstWord(describe(codecs.picture()))
                    + (codecs.picture().isEncoded()
                            ? ", " + codecs.quality().name().toLowerCase(Locale.ROOT) + " quality" : "")
                    + (codecs.size() == PictureSize.PHONE ? ", at most 720 lines" : "")
                    + onCard(settings)
                    + "; " + firstWord(describe(codecs.sound()));
        };
    }

    private static String describeWidth(Optional<Long> maxWidth) {
        return maxWidth.map(width -> ", at most " + width + " pixels wide").orElse("");
    }

    private static String onCard(Settings settings) {
        return settings.encodeOn() == EncodeOn.GRAPHICS_CARD ? ", on the graphics card" : "";
    }

    private static String firstWord(String description) {
        return description.split(",", 2)[0];
    }
}
