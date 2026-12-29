package com.metopsis.core;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;
import static org.assertj.core.api.Assertions.within;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.text.ParseException;
import java.time.Duration;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalLong;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

/** The files were written by ffprobe 9.1. */
class MediaInfoMapperTest {

    private static final Input FILE = Input.of(Films.FILE);

    private static MediaInfo read(String file) throws IOException, ParseException {
        try (InputStream json = MediaInfoMapperTest.class.getResourceAsStream(file)) {
            return MediaInfoMapper.map(FILE, new String(json.readAllBytes(), StandardCharsets.UTF_8));
        }
    }

    /** A file with one stream. */
    private static MediaStream stream(String values) throws ParseException {
        return MediaInfoMapper.map(FILE,
                "{\"streams\":[{\"index\":0," + values + "}],\"format\":{\"format_name\":\"x\"}}")
                .streams()
                .getFirst();
    }

    private static MediaInfo format(String values) throws ParseException {
        return MediaInfoMapper.map(FILE, "{\"format\":{" + values + "}}");
    }

    @Test
    void readsTheContainer() throws IOException, ParseException {
        MediaInfo movie = read("movie.json");

        assertThat(movie.formatName()).isEqualTo("matroska,webm");
        assertThat(movie.duration()).contains(Duration.ofMillis(1023));
        assertThat(movie.sizeBytes()).hasValue(29_429);
        assertThat(movie.bitRate()).hasValue(230_138);
        assertThat(movie.tags())
                .containsEntry("title", "Test movie")
                .containsEntry("MY_KEY.X", "a \"quoted\" \\ value");
        assertThat(movie.properties())
                .containsOnlyKeys(
                        "filename", "nb_streams", "nb_programs", "nb_stream_groups", "format_long_name", "start_time",
                        "probe_score")
                .containsEntry("format_long_name", "Matroska / WebM");
        assertThat(movie.rawJson()).contains("\"nb_streams\": 4");
    }

    @Test
    void readsEachKindOfStream() throws IOException, ParseException {
        MediaInfo movie = read("movie.json");

        assertThat(movie.streams()).extracting(MediaStream::index).containsExactly(0, 1, 2, 3);
        assertThat(movie.videoStreams()).singleElement().satisfies(video -> {
            assertThat(video.hasCodec(VideoCodec.H264)).isTrue();
            assertThat(video.hasCodec(VideoCodec.H265)).isFalse();
            assertThat(video.width()).isEqualTo(128);
            assertThat(video.height()).isEqualTo(72);
            assertThat(video.rotation()).isEqualTo(Rotation.NONE);
            assertThat(video.frameRate().orElseThrow()).isCloseTo(29.97, within(0.001));
            assertThat(video.hasPixelFormat(PixelFormat.YUV420P)).isTrue();
            assertThat(video.hasPixelFormat(PixelFormat.NV12)).isFalse();
            assertThat(video.bitRate()).isEmpty();
            assertThat(video.isCoverArt()).isFalse();
            assertThat(video.properties())
                    .containsEntry("profile", "High")
                    .containsEntry("avg_frame_rate", "30000/1001")
                    .doesNotContainKeys("index", "codec_name", "codec_type", "width", "height", "pix_fmt", "tags");
        });
        assertThat(movie.audioStreams()).singleElement().satisfies(audio -> {
            assertThat(audio.hasCodec(AudioCodec.AAC)).isTrue();
            assertThat(audio.hasCodec(AudioCodec.MP3)).isFalse();
            assertThat(audio.sampleRate()).isEqualTo(44_100);
            assertThat(audio.channels()).isEqualTo(2);
            assertThat(audio.channelLayout()).contains("stereo");
            assertThat(audio.language()).contains("ger");
            assertThat(audio.properties())
                    .containsEntry("sample_fmt", "fltp")
                    .doesNotContainKeys("sample_rate", "channels", "channel_layout");
        });
        assertThat(movie.subtitleStreams()).singleElement().satisfies(subtitle -> {
            assertThat(subtitle.hasCodec(SubtitleCodec.SUBRIP)).isTrue();
            assertThat(subtitle.hasCodec(SubtitleCodec.ASS)).isFalse();
            assertThat(subtitle.dispositions()).containsExactly(Disposition.FORCED);
            assertThat(subtitle.isDefault()).isFalse();
            assertThat(subtitle.language()).isEmpty();
        });
        assertThat(movie.streams().getLast()).isInstanceOfSatisfying(OtherStream.class, font -> {
            assertThat(font.type()).contains(StreamType.ATTACHMENT);
            assertThat(font.codecName()).contains("ttf");
            assertThat(font.tags()).containsEntry("filename", "font.ttf");
            assertThat(font.properties()).doesNotContainKey("codec_type");
        });
    }

    @Test
    void readsChapters() throws IOException, ParseException {
        assertThat(read("movie.json").chapters())
                .containsExactly(
                        new Chapter(Duration.ZERO, Duration.ofMillis(500), Optional.of("Intro")),
                        new Chapter(Duration.ofMillis(500), Duration.ofSeconds(1), Optional.empty()));
    }

    @Test
    void readsRotation() throws IOException, ParseException {
        assertThat(read("rotated.json").videoStreams().getFirst().rotation()).isEqualTo(Rotation.CLOCKWISE_90);
    }

    @ParameterizedTest
    @CsvSource({
        "0, NONE", "-90, CLOCKWISE_90", "90, CLOCKWISE_270", "180, CLOCKWISE_180", "-180, CLOCKWISE_180",
        "270, CLOCKWISE_90",
        "-360, NONE", "45, OTHER", "1, OTHER"
    })
    void turnsFFmpegsAngleAround(int degrees, Rotation expected) {
        assertThat(Rotation.ofCounterclockwise(degrees)).isEqualTo(expected);
    }

    @Test
    void recognisesCoverArtAndGivesItNoFrameRate() throws IOException, ParseException {
        MediaInfo song = read("song.json");

        assertThat(song.mayBe(Container.MP3)).isTrue();
        assertThat(song.videoStreams()).singleElement().satisfies(cover -> {
            assertThat(cover.isCoverArt()).isTrue();
            assertThat(cover.frameRate()).isEmpty();
        });
    }

    @Test
    void tellsWhatAFormatMayBe() throws ParseException {
        MediaInfo mp4 = format("\"format_name\":\"mov,mp4,m4a,3gp,3g2,mj2\"");

        assertThat(mp4.mayBe(Container.MP4)).isTrue();
        assertThat(mp4.mayBe(Container.MOV)).isTrue();
        assertThat(mp4.mayBe(Container.MATROSKA)).isFalse();
        assertThat(format("\"format_name\":\"mp3x\"").mayBe(Container.MP3)).isFalse();
    }

    @Test
    void leavesUnknownFactsEmpty() throws ParseException {
        MediaInfo info = format("\"format_name\":\"x\",\"duration\":\"N/A\",\"size\":\"N/A\"");

        assertThat(info.duration()).isEmpty();
        assertThat(info.sizeBytes()).isEmpty();
        assertThat(info.bitRate()).isEmpty();
        assertThat(info.streams()).isEmpty();
        assertThat(info.chapters()).isEmpty();
        assertThat(info.properties()).isEmpty();
        assertThat(stream("\"codec_type\":\"video\""))
                .isInstanceOfSatisfying(VideoStream.class, video -> {
                    assertThat(video.codecName()).isEmpty();
                    assertThat(video.width()).isZero();
                    assertThat(video.frameRate()).isEmpty();
                    assertThat(video.hasCodec(VideoCodec.H264)).isFalse();
                });
        assertThat(stream("\"codec_type\":\"audio\",\"bit_rate\":\"128000\""))
                .isInstanceOfSatisfying(AudioStream.class, audio -> {
                    assertThat(audio.sampleRate()).isZero();
                    assertThat(audio.bitRate()).isEqualTo(OptionalLong.of(128_000));
                });
    }

    @Test
    void acceptsWhatIsNewerThanMetopsis() throws ParseException {
        MediaStream hologram = stream("\"codec_type\":\"hologram\",\"codec_name\":\"h999\",\"disposition\":"
                + "{\"default\":1,\"glowing\":1}");

        assertThat(hologram).isInstanceOfSatisfying(OtherStream.class, other -> {
            assertThat(other.type()).isEmpty();
            assertThat(other.codecName()).contains("h999");
            assertThat(other.isDefault()).isTrue();
            assertThat(other.dispositions()).containsExactly(Disposition.DEFAULT);
            assertThat(other.properties()).isEqualTo(Map.of("codec_type", "hologram"));
        });
        assertThat(stream("\"index\":0")).isInstanceOf(OtherStream.class);
    }

    @Test
    void usesTheNominalFrameRateIfThereIsNoAverage() throws ParseException {
        assertThat(stream("\"codec_type\":\"video\",\"avg_frame_rate\":\"0/0\",\"r_frame_rate\":\"25/1\""))
                .isInstanceOfSatisfying(VideoStream.class, video -> assertThat(video.frameRate()).hasValue(25));
    }

    @ParameterizedTest
    @CsvSource(
            value = {"language|eng|eng", "LANGUAGE|deu|deu", "language|und|", "language|UND|", "language|' '|"},
            delimiter = '|')
    void readsTheLanguage(String key, String value, String expected) throws ParseException {
        assertThat(stream("\"codec_type\":\"audio\",\"tags\":{\"" + key + "\":\"" + value + "\"}").language())
                .isEqualTo(Optional.ofNullable(expected));
    }

    @Test
    void recognisesEveryCodecByFfprobesName() {
        assertThat(VideoCodec.values())
                .extracting(VideoCodec::ffprobeName)
                .containsExactly("h264", "hevc", "av1", "vp9", "vp8", "mpeg2video", "prores");
        assertThat(AudioCodec.values())
                .extracting(AudioCodec::ffprobeName)
                .containsExactly("aac", "mp3", "opus", "vorbis", "flac", "alac", "ac3", "eac3");
        assertThat(SubtitleCodec.values())
                .extracting(SubtitleCodec::ffprobeName)
                .containsExactly("subrip", "ass", "webvtt", "mov_text", "dvd_subtitle", "hdmv_pgs_subtitle");
    }

    @Test
    void knowsEveryDispositionThatFfprobeReports() throws IOException, ParseException {
        String json = read("movie.json").rawJson().replaceAll("\": 0(?=[,\\s])", "\": 1");

        assertThat(MediaInfoMapper.map(FILE, json).audioStreams().getFirst().dispositions())
                .containsExactlyInAnyOrder(Disposition.values());
    }

    @Test
    void returnsValuesThatCannotBeChanged() throws IOException, ParseException {
        MediaInfo movie = read("movie.json");

        assertThat(movie.streams()).isUnmodifiable();
        assertThat(movie.chapters()).isUnmodifiable();
        assertThat(movie.videoStreams()).isUnmodifiable();
        assertThat(movie.tags()).isUnmodifiable();
        assertThat(movie.streams().getFirst().properties()).isUnmodifiable();
        assertThat(movie.streams().getFirst().tags()).isUnmodifiable();
        assertThat(movie.streams().getFirst().dispositions()).isUnmodifiable();
    }

    @ParameterizedTest
    @ValueSource(
            strings = {
                "", "{}", "{\"format\":{}}", "{\"streams\":[{}],\"format\":{\"format_name\":\"x\"}}", "{\"format\":"
            })
    void rejectsAnAnswerThatIsNotComplete(String json) {
        assertThatExceptionOfType(ParseException.class).isThrownBy(() -> MediaInfoMapper.map(FILE, json));
    }
}
