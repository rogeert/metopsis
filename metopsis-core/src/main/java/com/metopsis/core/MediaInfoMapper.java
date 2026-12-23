package com.metopsis.core;

import java.text.ParseException;
import java.util.Arrays;
import java.util.EnumSet;
import java.util.List;
import java.util.Optional;
import java.util.OptionalDouble;
import java.util.Set;
import java.util.stream.Collectors;

/** Turns ffprobe's JSON into a {@link MediaInfo}. */
final class MediaInfoMapper {

    /** ffprobe's own way to say that it doesn't know. */
    private static final int UNKNOWN = 0;

    private static final String MARKED = "1";

    private static final Set<ProbeKey> TYPED_IN_FORMAT =
            EnumSet.of(ProbeKey.FORMAT_NAME, ProbeKey.DURATION, ProbeKey.SIZE, ProbeKey.BIT_RATE);
    private static final Set<ProbeKey> TYPED_IN_EVERY_STREAM =
            EnumSet.of(ProbeKey.INDEX, ProbeKey.CODEC_NAME, ProbeKey.CODEC_TYPE);
    private static final Set<ProbeKey> TYPED_IN_VIDEO =
            EnumSet.of(ProbeKey.WIDTH, ProbeKey.HEIGHT, ProbeKey.PIX_FMT, ProbeKey.BIT_RATE);
    private static final Set<ProbeKey> TYPED_IN_AUDIO =
            EnumSet.of(ProbeKey.SAMPLE_RATE, ProbeKey.CHANNELS, ProbeKey.CHANNEL_LAYOUT, ProbeKey.BIT_RATE);

    private MediaInfoMapper() {}

    /**
     * Reads ffprobe's complete answer.
     *
     * @param input what ffprobe was asked about
     * @throws ParseException if it isn't JSON, or lacks what every answer has
     */
    static MediaInfo map(Input input, String json) throws ParseException {
        ProbeValues root = new ProbeValues(JsonReader.readObject(json));
        ProbeValues format = root.object(ProbeKey.FORMAT);
        String formatName = format.text(ProbeKey.FORMAT_NAME)
                .orElseThrow(() -> new ParseException("The answer has no " + ProbeKey.FORMAT_NAME.text(), 0));
        List<ProbeValues> streams = root.objects(ProbeKey.STREAMS);
        if (streams.stream().anyMatch(stream -> stream.integer(ProbeKey.INDEX).isEmpty())) {
            throw new ParseException("A stream has no " + ProbeKey.INDEX.text(), 0);
        }
        return new MediaInfo(
                input,
                formatName,
                format.seconds(ProbeKey.DURATION),
                format.number(ProbeKey.SIZE),
                format.number(ProbeKey.BIT_RATE),
                streams.stream().map(MediaInfoMapper::stream).toList(),
                root.objects(ProbeKey.CHAPTERS).stream().flatMap(chapter -> chapter(chapter).stream()).toList(),
                format.object(ProbeKey.TAGS).texts(),
                format.textsExcept(TYPED_IN_FORMAT),
                json);
    }

    private static MediaStream stream(ProbeValues stream) {
        Optional<StreamType> type = stream.text(ProbeKey.CODEC_TYPE).flatMap(StreamType::ofFfprobeName);
        return switch (type.orElse(null)) {
            case VIDEO -> video(stream);
            case AUDIO -> audio(stream);
            case SUBTITLE -> new SubtitleStream(
                    index(stream),
                    stream.text(ProbeKey.CODEC_NAME),
                    dispositions(stream),
                    stream.object(ProbeKey.TAGS).texts(),
                    stream.textsExcept(TYPED_IN_EVERY_STREAM));
            case DATA, ATTACHMENT -> other(stream, type, TYPED_IN_EVERY_STREAM);
            case null -> other(stream, type, EnumSet.of(ProbeKey.INDEX, ProbeKey.CODEC_NAME));
        };
    }

    private static VideoStream video(ProbeValues stream) {
        Set<Disposition> dispositions = dispositions(stream);
        return new VideoStream(
                index(stream),
                stream.text(ProbeKey.CODEC_NAME),
                stream.integer(ProbeKey.WIDTH).orElse(UNKNOWN),
                stream.integer(ProbeKey.HEIGHT).orElse(UNKNOWN),
                rotation(stream),
                dispositions.contains(Disposition.ATTACHED_PIC) ? OptionalDouble.empty() : frameRate(stream),
                stream.text(ProbeKey.PIX_FMT),
                stream.number(ProbeKey.BIT_RATE),
                dispositions,
                stream.object(ProbeKey.TAGS).texts(),
                stream.textsExcept(union(TYPED_IN_EVERY_STREAM, TYPED_IN_VIDEO)));
    }

    private static AudioStream audio(ProbeValues stream) {
        return new AudioStream(
                index(stream),
                stream.text(ProbeKey.CODEC_NAME),
                stream.integer(ProbeKey.SAMPLE_RATE).orElse(UNKNOWN),
                stream.integer(ProbeKey.CHANNELS).orElse(UNKNOWN),
                stream.text(ProbeKey.CHANNEL_LAYOUT),
                stream.number(ProbeKey.BIT_RATE),
                dispositions(stream),
                stream.object(ProbeKey.TAGS).texts(),
                stream.textsExcept(union(TYPED_IN_EVERY_STREAM, TYPED_IN_AUDIO)));
    }

    private static OtherStream other(ProbeValues stream, Optional<StreamType> type, Set<ProbeKey> typed) {
        return new OtherStream(
                index(stream),
                stream.text(ProbeKey.CODEC_NAME),
                type,
                dispositions(stream),
                stream.object(ProbeKey.TAGS).texts(),
                stream.textsExcept(typed));
    }

    private static int index(ProbeValues stream) {
        return stream.integer(ProbeKey.INDEX).orElseThrow();
    }

    private static Set<Disposition> dispositions(ProbeValues stream) {
        ProbeValues marks = stream.object(ProbeKey.DISPOSITION);
        return Arrays.stream(Disposition.values())
                .filter(disposition -> marks.text(disposition.ffprobeName()).filter(MARKED::equals).isPresent())
                .collect(Collectors.toUnmodifiableSet());
    }

    private static Rotation rotation(ProbeValues stream) {
        return stream.objects(ProbeKey.SIDE_DATA_LIST).stream()
                .flatMapToInt(sideData -> sideData.integer(ProbeKey.ROTATION).stream())
                .mapToObj(Rotation::ofCounterclockwise)
                .findFirst()
                .orElse(Rotation.NONE);
    }

    private static OptionalDouble frameRate(ProbeValues stream) {
        OptionalDouble average = stream.fraction(ProbeKey.AVG_FRAME_RATE);
        return average.isPresent() ? average : stream.fraction(ProbeKey.R_FRAME_RATE);
    }

    private static Optional<Chapter> chapter(ProbeValues chapter) {
        return chapter.seconds(ProbeKey.START_TIME)
                .flatMap(start -> chapter.seconds(ProbeKey.END_TIME)
                        .map(end -> new Chapter(start, end, Tags.title(chapter.object(ProbeKey.TAGS).texts()))));
    }

    private static Set<ProbeKey> union(Set<ProbeKey> first, Set<ProbeKey> second) {
        Set<ProbeKey> union = EnumSet.copyOf(first);
        union.addAll(second);
        return union;
    }
}
