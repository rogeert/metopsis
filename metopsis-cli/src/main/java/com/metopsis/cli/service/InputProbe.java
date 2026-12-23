package com.metopsis.cli.service;

import com.metopsis.cli.protocol.Locations;
import com.metopsis.cli.protocol.MediaSummary;
import com.metopsis.cli.protocol.Refusal;
import com.metopsis.core.FFmpeg;
import com.metopsis.core.FFmpegFailedException;
import com.metopsis.core.MediaInfo;
import com.metopsis.core.Rotation;
import com.metopsis.core.SubtitleStream;
import com.metopsis.core.VideoStream;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.util.Optional;
import java.util.OptionalLong;
import java.util.Set;
import java.util.function.Predicate;

/** Finds out what an input contains. */
final class InputProbe {

    private static final String TRANSFER = "color_transfer";
    private static final Set<String> HDR_TRANSFERS = Set.of("smpte2084", "arib-std-b67");

    private final FFmpeg ffmpeg;

    InputProbe(FFmpeg ffmpeg) {
        this.ffmpeg = ffmpeg;
    }

    MediaSummary summary(String input) throws RefusedException, InterruptedException {
        return summaryOf(input, read(input));
    }

    MediaInfo read(String input) throws RefusedException, InterruptedException {
        if (Locations.isAddress(input) && !Locations.isNetworkAddress(input)) {
            throw new RefusedException(Refusal.UNKNOWN_ADDRESS, input);
        }
        try {
            return Locations.isAddress(input) ? ffmpeg.probe(input) : ffmpeg.probe(Path.of(input));
        } catch (FFmpegFailedException e) {
            throw new RefusedException(Refusal.UNREADABLE_INPUT, reasonOf(e, input));
        } catch (InvalidPathException e) {
            throw new RefusedException(Refusal.INVALID, input);
        }
    }

    /** What FFmpeg said last. It begins with the input, which the user knows. */
    private static String reasonOf(FFmpegFailedException failure, String input) {
        if (failure.errors().isEmpty()) {
            return "";
        }
        String error = failure.errors().getLast();
        int name = error.indexOf(input + ": ");
        return name < 0 ? error : error.substring(name + input.length() + 2);
    }

    static MediaSummary summaryOf(String input, MediaInfo media) {
        Optional<VideoStream> film = filmIn(media);
        OptionalLong size = media.sizeBytes();
        return new MediaSummary(
                media.duration(),
                film.map(InputProbe::frameOf),
                media.audioStreams().size(),
                media.subtitleStreams().size(),
                Math.toIntExact(media.subtitleStreams().stream()
                        .filter(Predicate.not(SubtitleStream::isConvertible))
                        .count()),
                size.isPresent() ? Optional.of(size.getAsLong()) : Optional.empty(),
                FastCut.endingFor(input, media, film.isPresent()));
    }

    /** The moving picture; empty for sound only, even with a cover. */
    static Optional<VideoStream> filmIn(MediaInfo media) {
        return media.videoStreams().stream().filter(stream -> !stream.isCoverArt()).findFirst();
    }

    private static MediaSummary.Frame frameOf(VideoStream film) {
        boolean hdr = Optional.ofNullable(film.properties().get(TRANSFER)).filter(HDR_TRANSFERS::contains).isPresent();
        boolean isOnItsSide = film.rotation() == Rotation.CLOCKWISE_90 || film.rotation() == Rotation.CLOCKWISE_270;
        return isOnItsSide
                ? new MediaSummary.Frame(film.height(), film.width(), hdr)
                : new MediaSummary.Frame(film.width(), film.height(), hdr);
    }
}
