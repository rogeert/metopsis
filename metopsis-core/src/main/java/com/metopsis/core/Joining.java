package com.metopsis.core;

import java.math.BigDecimal;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.stream.Collectors;
import java.util.stream.IntStream;

/**
 * Works out the command that joins films. All of them are brought to one size, rate and kind of sound, and then
 * encoded: copied, films that aren't alike in everything give a broken one, and FFmpeg reports success.
 */
final class Joining {

    private static final int FEWEST = 2;
    private static final int MOST = 50;

    /** Recordings of a screen can claim 1000 pictures per second. */
    private static final double MOST_FRAMES = 60;
    private static final double USUAL_FRAME_RATE = 30;


    private static final String PICTURE = "[v]";
    private static final String UPLOADED = "[card]";
    private static final String SOUND = "[a]";

    private final List<MediaInfo> films;
    private final int width;
    private final int height;
    private final String frameRate;
    private final boolean hasSound;

    private Joining(List<MediaInfo> films) {
        this.films = films;
        VideoStream first = pictureOf(films.getFirst());
        ShownSize size = ShownSize.of(first);
        width = ShownSize.evenDown(size.width());
        height = ShownSize.evenDown(size.height());
        frameRate = BigDecimal.valueOf(Math.min(MOST_FRAMES, first.frameRate().orElse(USUAL_FRAME_RATE)))
                .toPlainString();
        hasSound = films.stream().anyMatch(film -> !film.audioStreams().isEmpty());
    }

    static FFmpegCommand of(List<MediaInfo> films, Path target, VideoEncoder encoder) {
        if (films.size() < FEWEST || films.size() > MOST) {
            throw new IllegalArgumentException(
                    "From " + FEWEST + " to " + MOST + " films can be joined, but not " + films.size() + ".");
        }
        FilmFormat.checkForEncoding(target);
        FFmpegCommand command = new Joining(List.copyOf(films)).command(target, encoder);
        films.stream().distinct().forEach(film -> HdrFormat.warnAbout(pictureOf(film), target));
        LeftOut.warnAboutSubtitles(films, target);
        return command;
    }

    private static VideoStream pictureOf(MediaInfo film) {
        return MainStreams.film(film).orElseThrow(() -> new IllegalArgumentException(
                RecipeCommand.nameOf(film) + " has no picture. Only films can be joined."));
    }

    private FFmpegCommand command(Path target, VideoEncoder encoder) {
        String upload = encoder.uploadInGraph(FilmFormat.PIXELS);
        Output output = FilmFormat.encodePicture(
                FilmFormat.into(target).option(Flag.MAP.text(), upload.isEmpty() ? PICTURE : UPLOADED),
                encoder.afterGraph());
        if (hasSound) {
            output = output.option(Flag.MAP.text(), SOUND)
                    .audioCodec(AudioCodec.AAC)
                    .audioKbps(AacSettings.kbpsFor(AacSettings.STEREO_CHANNELS));
        }
        return RecipeCommand.of(
                        films.stream().map(MediaInfo::input).toList(),
                        List.of(FilmFormat.withoutChapters(output)),
                        List.of(target))
                .option(Flag.COMPLEX_FILTER.text(),
                        filter() + (upload.isEmpty() ? "" : ";" + PICTURE + "null" + upload + UPLOADED))
                .expectedLength(lengthOfAll());
    }

    private Optional<Duration> lengthOfAll() {
        return films.stream().map(MediaInfo::duration)
                .reduce(Optional.of(Duration.ZERO), (sum, next) -> sum.flatMap(all -> next.map(all::plus)))
                .filter(Duration::isPositive);
    }

    private String filter() {
        String parts = IntStream.range(0, films.size())
                .mapToObj(i -> pictureFilter(i) + (hasSound ? soundFilter(i) : ""))
                .collect(Collectors.joining());
        String inOrder = IntStream.range(0, films.size())
                .mapToObj(i -> label("v", i) + (hasSound ? label("a", i) : ""))
                .collect(Collectors.joining());
        return parts + inOrder + "concat=n=" + films.size() + ":v=1:a=" + (hasSound ? 1 : 0) + PICTURE
                + (hasSound ? SOUND : "");
    }

    /** As large as possible in the size of the first film, with black bars around it if its shape is another one. */
    private String pictureFilter(int index) {
        VideoStream picture = pictureOf(films.get(index));
        ShownSize shown = ShownSize.of(picture);
        double scale = Math.min(width / shown.width(), height / shown.height());
        int scaledWidth = Math.min(width, ShownSize.even(shown.width() * scale));
        int scaledHeight = Math.min(height, ShownSize.even(shown.height() * scale));
        return String.format(
                Locale.ROOT, "[%d:%d]scale=%d:%d,setsar=1%s,pad=%d:%d:-1:-1,%s,format=%s%s;",
                index, picture.index(), scaledWidth, scaledHeight, HdrFormat.toSdr(picture), width,
                height,
                SteadyPicture.filter(films.get(index), picture, Duration.ZERO, frameRate),
                PixelFormat.YUV420P.ffmpegName(), label("v", index));
    }

    private String soundFilter(int index) {
        MediaInfo film = films.get(index);
        return MainStreams.sound(film)
                .map(sound -> String.format(
                        Locale.ROOT,
                        "[%d:%d]aresample=%d:async=1:first_pts=0,aformat=sample_fmts=fltp:channel_layouts=stereo%s;",
                        index, sound.index(), AacSettings.USUAL_SAMPLE_RATE, label("a", index)))
                .orElseGet(() -> String.format(
                        Locale.ROOT, "anullsrc=r=%d:cl=stereo,atrim=duration=%s%s;",
                        AacSettings.USUAL_SAMPLE_RATE, Arguments.seconds(lengthOf(film)), label("a", index)));
    }

    private static Duration lengthOf(MediaInfo film) {
        return StreamEnd.of(film, pictureOf(film)).orElseThrow(() -> new IllegalArgumentException(
                RecipeCommand.nameOf(film) + " has no sound, and its length is unknown, so Metopsis can't tell how much"
                        + " silence it needs. Convert it to MP4 first."));
    }

    private static String label(String name, int number) {
        return "[" + name + number + "]";
    }
}
