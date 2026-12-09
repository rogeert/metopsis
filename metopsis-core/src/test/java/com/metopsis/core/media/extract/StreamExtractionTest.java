package com.metopsis.core.media.extract;

import static com.metopsis.core.media.TestStreams.audio;
import static com.metopsis.core.media.TestStreams.header;
import static com.metopsis.core.media.TestStreams.probe;
import static com.metopsis.core.media.TestStreams.subtitle;
import static com.metopsis.core.media.TestStreams.video;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.metopsis.core.probe.AudioStream;
import com.metopsis.core.probe.OtherStream;
import com.metopsis.core.probe.ProbeResult;
import com.metopsis.core.media.MediaPlanningException;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.Set;
import org.junit.jupiter.api.Test;

class StreamExtractionTest {

  private static final Path IN = Path.of("/media/in/movie.mkv").toAbsolutePath();

  /** video 0, audio 1 (eac3 ita, 5.1), audio 2 (dts eng), subtitles 3 (subrip ita), 4 (PGS eng), 5 (mov_text), 6 attachment. */
  private static ProbeResult movie() {
    AudioStream dts = new AudioStream(header(2, "dts", "eng", Set.of()), OptionalInt.of(48000), OptionalInt.of(6), Optional.empty(), Optional.empty());
    return probe(
        Duration.ofMinutes(100),
        video(1920, 1080, "24000/1001"),
        audio(1, "ita", true),
        dts,
        subtitle(3, "subrip", "ita", false),
        subtitle(4, "hdmv_pgs_subtitle", "eng", false),
        subtitle(5, "mov_text", "fra", false),
        new OtherStream(header(6, "ttf", null, Set.of()), "attachment"));
  }

  private static String out(String name) {
    return Path.of("/media/out", name).toAbsolutePath().toString().replace('\\', '/');
  }

  private static List<String> args(StreamExtraction.Request request) {
    return StreamExtraction.plan(movie(), request).command().toArguments();
  }

  private static List<String> expected(String... tail) {
    List<String> head = List.of("-hide_banner", "-loglevel", "level+info", "-y", "-i", IN.toString().replace('\\', '/'));
    return java.util.stream.Stream.concat(head.stream(), java.util.stream.Stream.of(tail)).toList();
  }

  private static StreamExtraction.Request copy(int stream, String output) {
    return StreamExtraction.Request.copy(IN, stream, Path.of(out(output)));
  }

  @Test
  void copiesAnAudioTrackIntoAContainerThatTakesIt() {
    assertEquals(expected("-map", "0:1", "-f", "eac3", "-c:a", "copy", out("movie.it.eac3")), args(copy(1, "movie.it.eac3")));
    assertEquals(expected("-map", "0:2", "-f", "matroska", "-c:a", "copy", out("movie.en.mka")), args(copy(2, "movie.en.mka")));
    assertEquals("stream 1 (eac3 ita) copied into .mp4", StreamExtraction.plan(movie(), copy(1, "movie.it.mp4")).description());
    // the ipod muxer FFmpeg picks for .m4a takes AAC, ALAC and AC-3 only
    assertEquals(
        "stream 1 (eac3 ita) cannot be copied into .m4a; it fits .eac3, .ec3, .mov, .mp4, .mka, or set codec: aac to re-encode it",
        assertThrows(MediaPlanningException.class, () -> args(copy(1, "movie.it.m4a"))).getMessage());
  }

  @Test
  void reencodesAudioToAacWithABitrateForItsChannels() {
    StreamExtraction.Request aac = new StreamExtraction.Request(IN, 2, Path.of(out("movie.en.m4a")), StreamExtraction.Codec.AAC, OptionalInt.empty());
    StreamExtraction.Plan plan = StreamExtraction.plan(movie(), aac);
    assertEquals(expected("-map", "0:2", "-f", "ipod", "-c:a", "aac", "-b:a", "384k", out("movie.en.m4a")), plan.command().toArguments());
    assertEquals(Set.of("aac"), plan.requirements().encoders());
    StreamExtraction.Request low = new StreamExtraction.Request(IN, 2, Path.of(out("movie.en.m4a")), StreamExtraction.Codec.AAC, OptionalInt.of(160));
    assertEquals(expected("-map", "0:2", "-f", "ipod", "-c:a", "aac", "-b:a", "160k", out("movie.en.m4a")), args(low));
  }

  @Test
  void convertsTextSubtitlesToTheExtensionsFormat() {
    assertEquals(expected("-map", "0:3", "-f", "srt", "-c:s", "srt", out("movie.it.srt")), args(copy(3, "movie.it.srt")));
    assertEquals(expected("-map", "0:3", "-f", "webvtt", "-c:s", "webvtt", out("movie.it.vtt")), args(copy(3, "movie.it.vtt")));
    // FFmpeg cannot choose a muxer for .mks by itself
    assertEquals(expected("-map", "0:3", "-f", "matroska", "-c:s", "copy", out("movie.it.mks")), args(copy(3, "movie.it.mks")));
    assertEquals(expected("-map", "0:5", "-f", "matroska", "-c:s", "srt", out("movie.fr.mks")), args(copy(5, "movie.fr.mks")), "Matroska cannot hold mov_text");
    assertEquals(expected("-map", "0:4", "-f", "sup", "-c:s", "copy", out("movie.en.sup")), args(copy(4, "movie.en.sup")));
  }

  @Test
  void refusesWhatWouldFailOrNeedOcrWithTheFix() {
    assertEquals(
        "stream 4 (hdmv_pgs_subtitle eng) is an image subtitle: turning it into .srt needs OCR, which Metopsis does not do; extract it to .sup or .mks",
        assertThrows(MediaPlanningException.class, () -> args(copy(4, "movie.en.srt"))).getMessage());
    assertEquals(
        "stream 2 (dts eng) cannot be copied into .m4a; it fits .dts, .mov, .mp4, .mka, or set codec: aac to re-encode it",
        assertThrows(MediaPlanningException.class, () -> args(copy(2, "movie.en.m4a"))).getMessage());
    assertEquals(
        "the source has no stream 9; it has 0 video (h264), 1 audio (eac3), 2 audio (dts), 3 subtitles (subrip), 4 subtitles (hdmv_pgs_subtitle),"
            + " 5 subtitles (mov_text), 6 attachment (ttf)",
        assertThrows(MediaPlanningException.class, () -> args(copy(9, "x.mka"))).getMessage());
    assertEquals(
        "stream 6 (ttf) is an attachment stream, not video, audio or subtitles: it cannot be extracted",
        assertThrows(MediaPlanningException.class, () -> args(copy(6, "font.ttf"))).getMessage());
    assertEquals(
        "the output " + Path.of(out("movie")) + " needs an extension (.mka, .srt, ...): it picks the format",
        assertThrows(MediaPlanningException.class, () -> args(copy(1, "movie"))).getMessage());
    assertTrue(assertThrows(MediaPlanningException.class, () -> args(copy(1, "movie.wma"))).getMessage().startsWith(".wma is not a format Metopsis extracts to"));
    assertThrows(MediaPlanningException.class, () -> args(new StreamExtraction.Request(IN, 3, Path.of(out("x.srt")), StreamExtraction.Codec.AAC, OptionalInt.empty())));
    assertThrows(IllegalArgumentException.class, () -> new StreamExtraction.Request(IN, 1, Path.of(out("x.mka")), StreamExtraction.Codec.COPY, OptionalInt.of(128)));
  }

  @Test
  void copiesVideoIntoMatroskaOrAContainerForItsCodec() {
    assertEquals(expected("-map", "0:0", "-f", "matroska", "-c:v", "copy", out("movie.mkv")), args(copy(0, "movie.mkv")));
    assertEquals(expected("-map", "0:0", "-f", "mp4", "-c:v", "copy", out("movie.mp4")), args(copy(0, "movie.mp4")));
    assertThrows(MediaPlanningException.class, () -> args(copy(0, "movie.webm")));
    ProbeResult hevc = probe(Duration.ofMinutes(1), new com.metopsis.core.probe.VideoStream(
        header(0, "hevc", null, Set.of()), 3840, 2160, Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(),
        Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(), OptionalInt.empty()));
    assertEquals(
        expected("-map", "0:0", "-f", "mov", "-c:v", "copy", "-tag:v", "hvc1", out("movie.mov")),
        StreamExtraction.plan(hevc, copy(0, "movie.mov")).command().toArguments(),
        "Apple players play HEVC in MP4/MOV only tagged hvc1");
    assertThrows(MediaPlanningException.class, () -> StreamExtraction.plan(hevc, copy(0, "movie.m4v")));
  }

  @Test
  void suggestsTheCodecsOwnFileType() {
    ProbeResult m = movie();
    assertEquals(
        List.of("mkv", "eac3", "dts", "srt", "sup", "srt", "bin"),
        m.streams().stream().map(StreamExtraction::defaultExtension).toList());
  }
}
