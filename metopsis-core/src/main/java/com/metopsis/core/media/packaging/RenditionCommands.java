package com.metopsis.core.media.packaging;

import com.metopsis.core.command.FFmpegCommand;
import com.metopsis.core.command.FilePaths;
import com.metopsis.core.command.GlobalOptions;
import com.metopsis.core.command.Input;
import com.metopsis.core.command.Output;
import com.metopsis.core.command.StreamSpecifier;
import com.metopsis.core.filter.Filter;
import com.metopsis.core.filter.FilterChain;
import com.metopsis.core.filter.Filters;
import com.metopsis.core.hls.MediaPlaylist;
import com.metopsis.core.hls.PlaylistWriter;
import com.metopsis.core.media.hardware.HardwareProfile;
import com.metopsis.core.media.ladder.VideoRendition;
import com.metopsis.core.probe.VideoStream;
import java.math.BigDecimal;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.Optional;

/**
 * The FFmpeg building blocks of one plan: inputs, the filter chain of a video rendition, and the
 * HLS output of each rendition. The {@link EncodingStrategy} decides how they are grouped into
 * processes.
 *
 * <p>Every rendition is its own HLS output, also in single-pass, where one process decodes once and
 * writes all of them. With one stream per output FFmpeg needs no {@code -var_stream_map}, so the
 * fMP4 init segment keeps its plain name ({@code init.mp4}); several streams in one HLS output
 * would get {@code init_0.mp4}, {@code init_1.mp4}, ...
 */
final class RenditionCommands {

  private final HlsRequest request;
  private final PackageLayout layout;
  private final Optional<VideoStream> source;
  private final List<Filter> preprocess;
  private final Optional<Duration> duration;

  RenditionCommands(
      HlsRequest request, PackageLayout layout, Optional<VideoStream> source, List<Filter> preprocess, Optional<Duration> duration) {
    this.request = request;
    this.layout = layout;
    this.source = source;
    this.preprocess = preprocess;
    this.duration = duration;
  }

  PackageLayout layout() {
    return layout;
  }

  Optional<Duration> duration() {
    return duration;
  }

  List<Filter> preprocess() {
    return preprocess;
  }

  // ---- commands --------------------------------------------------------------------------------

  /** A command that decodes video on the hardware profile. */
  FFmpegCommand videoCommand() {
    GlobalOptions global = request.hardware().configureGlobal(GlobalOptions.defaults().withOverwrite(true));
    return FFmpegCommand.create().global(global).input(request.hardware().configureInput(Input.of(request.source())));
  }

  /** A command that reads the source without hardware decoding: audio and subtitles. */
  FFmpegCommand plainCommand() {
    return FFmpegCommand.create().global(g -> g.withOverwrite(true)).input(Input.of(request.source()));
  }

  /** The source's video stream as a filter input. */
  FilterChain fromSource() {
    return FilterChain.from("0:" + source.orElseThrow().index());
  }

  /**
   * {@code chain}, then {@code before} (the source's preprocessing, unless it was done before a
   * split), the scaler of the hardware profile and a square sample aspect ratio, to {@code label}.
   */
  FilterChain scaled(FilterChain chain, List<Filter> before, VideoRendition v, String label) {
    FilterChain c = chain;
    for (Filter f : before) {
      c = c.then(f);
    }
    for (Filter f : request.hardware().scale(v.width(), v.height())) {
      c = c.then(f);
    }
    return c.then(Filters.setSampleAspectRatio("1")).to(label);
  }

  // ---- outputs ---------------------------------------------------------------------------------

  /**
   * The folder FFmpeg writes a rendition into: its own, or, when the package is encrypted, the
   * clear folder inside it that {@link SegmentEncryptor} encrypts from (FFmpeg 8 cannot encrypt
   * fMP4).
   */
  Path writeDir(Path renditionDir) {
    return request.encryption().isPresent() ? renditionDir.resolve(PackageLayout.CLEAR_FOLDER) : renditionDir;
  }

  /** The HLS output of one video rendition, fed by filter label {@code label}. */
  Output videoOutput(VideoRendition v, String label) {
    Path dir = writeDir(layout.dir(v));
    return hls(videoEncoding(Output.to(dir.resolve(PackageLayout.MEDIA_PLAYLIST)).mapLabel(label), v), dir);
  }

  /** The HLS output of one audio track, taken straight from the input. */
  Output audioOutput(AudioRendition a) {
    Path dir = writeDir(layout.dir(a));
    Output output = Output.to(dir.resolve(PackageLayout.MEDIA_PLAYLIST)).map(StreamSpecifier.stream(0, a.streamIndex()));
    AudioSettings audio = request.audio();
    return hls(
        output.audioCodec("aac").audioBitrate(audio.bitrateKbps() + "k").audioChannels(audio.channels()).audioSampleRate(audio.sampleRate()),
        dir);
  }

  private Output videoEncoding(Output output, VideoRendition v) {
    HardwareProfile hw = request.hardware();
    StreamSpecifier stream = StreamSpecifier.video(0);
    Output o = hw.configureEncoder(output, request.codec()).bitrate(stream, v.bitrateKbps() + "k");
    if (hw.supportsVbv(request.codec())) {
      o = o.maxRate(stream, v.maxRateKbps() + "k").bufferSize(stream, v.bufferSizeKbps() + "k");
    }
    Optional<String> levelOption = hw.levelOption(request.codec());
    if (levelOption.isPresent()) {
      o = o.option(levelOption.get(), stream, v.level().name());
    }
    // a key frame on every segment boundary: segments start decodable, renditions switch cleanly
    double segmentSeconds = request.segmentDuration().toMillis() / 1000.0;
    long gop = Math.max(1, Math.round(v.frameRate() * segmentSeconds));
    return o.option("-g:v", Long.toString(gop))
        .option("-force_key_frames:v", "expr:gte(t,n_forced*" + seconds(request.segmentDuration()) + ")");
  }

  private Output hls(Output output, Path directory) {
    SegmentFormat format = request.segmentFormat();
    Output o =
        output
            .format("hls")
            .option("-hls_time", seconds(request.segmentDuration()))
            .option("-hls_playlist_type", "vod")
            .option("-hls_flags", "independent_segments")
            .option("-hls_segment_type", format.ffmpegName());
    if (format == SegmentFormat.FMP4) {
      // relative to the playlist's directory; the default name, spelled out because the layout
      // depends on it
      o = o.option("-hls_fmp4_init_filename", PackageLayout.INIT_SEGMENT);
    }
    return o.option("-hls_segment_filename", FilePaths.argument(directory.resolve(PackageLayout.SEGMENT_PATTERN + format.extension())));
  }

  // ---- subtitles -------------------------------------------------------------------------------

  /** The WebVTT conversion of a subtitle track and, when the plan writes it, its media playlist. */
  List<PackagingStep> subtitleSteps(SubtitleRendition s) {
    Path dir = layout.dir(s);
    String vtt = PackageLayout.vttName(s.name());
    FFmpegCommand extract =
        plainCommand()
            .output(
                Output.to(dir.resolve(vtt)).map(StreamSpecifier.stream(0, s.streamIndex())).subtitleCodec("webvtt").format("webvtt"));
    String encodeId = "subtitle-" + s.name();
    String description = "Convert subtitles " + s.displayName() + " to WebVTT";
    if (!request.master().writesSubtitlePlaylists()) {
      return List.of(new PackagingStep.Encode(encodeId, description, PackagingStep.Kind.SUBTITLES, extract, List.of(dir), duration, List.of()));
    }
    // the selector skips subtitles when the duration is unknown
    Duration length = duration.orElseThrow();
    return List.of(
        new PackagingStep.Encode(encodeId, description, PackagingStep.Kind.SUBTITLES, extract, List.of(dir), duration, List.of()),
        new PackagingStep.WriteFile(
            "playlist-" + s.name(),
            "Write subtitle playlist " + s.name(),
            dir.resolve(PackageLayout.MEDIA_PLAYLIST),
            PlaylistWriter.write(MediaPlaylist.singleSegment(vtt, length)),
            List.of(encodeId)));
  }

  private static String seconds(Duration duration) {
    return BigDecimal.valueOf(duration.toMillis()).movePointLeft(3).stripTrailingZeros().toPlainString();
  }
}
