package com.metopsis.media.packaging;

import com.metopsis.core.command.FilePaths;
import com.metopsis.core.command.FFmpegCommand;
import com.metopsis.core.command.GlobalOptions;
import com.metopsis.core.command.Input;
import com.metopsis.core.command.Output;
import com.metopsis.core.command.StreamSpecifier;
import com.metopsis.core.filter.Filter;
import com.metopsis.core.filter.FilterChain;
import com.metopsis.core.filter.FilterGraph;
import com.metopsis.core.filter.Filters;
import com.metopsis.core.probe.AudioStream;
import com.metopsis.core.probe.ProbeResult;
import com.metopsis.core.probe.SubtitleStream;
import com.metopsis.core.probe.VideoStream;
import com.metopsis.hls.MasterPlaylist;
import com.metopsis.hls.MediaPlaylist;
import com.metopsis.hls.PlaylistWriter;
import com.metopsis.hls.Rendition;
import com.metopsis.hls.VariantStream;
import com.metopsis.media.MediaPlanningException;
import com.metopsis.media.Requirements;
import com.metopsis.media.hardware.HardwareProfile;
import com.metopsis.media.hardware.SourceTraits;
import com.metopsis.media.internal.Languages;
import com.metopsis.media.ladder.LadderPlanner;
import com.metopsis.media.ladder.VideoRendition;
import java.math.BigDecimal;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.OptionalDouble;
import java.util.OptionalLong;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * Turns a probed source and an {@link HlsRequest} into an {@link HlsPlan}. Pure: no I/O, no
 * processes; everything it decides is visible in the plan.
 *
 * <p>Output layout, the one of the original metopsis (identical for both strategies):
 *
 * <pre>
 * out/master.m3u8
 * out/video/1080p/playlist.m3u8, init.mp4, segment_00000.m4s ...   (one per ladder rung)
 * out/audio/it/playlist.m3u8, init.mp4, segment_00000.m4s ...      (one per audio track, ISO 639-1)
 * out/sub/it/playlist.m3u8, it.vtt                                 (forced tracks: sub/it-forced)
 * </pre>
 *
 * <p>With MPEG-TS segments there is no {@code init.mp4} and segments are {@code segment_00000.ts}.
 *
 * <p>Every rendition is its own HLS output, also in single-pass, where one FFmpeg process decodes
 * once and writes all of them. With one stream per output FFmpeg needs no {@code
 * -var_stream_map}, so the fMP4 init segment keeps its plain name ({@code init.mp4}); several
 * streams in one HLS output would get {@code init_0.mp4}, {@code init_1.mp4}, ...
 *
 * <p>FFmpeg writes the media playlists; the master playlist is written from the plan, so names,
 * languages, groups and {@code CODECS} are the same whichever strategy produced the media.
 */
public final class HlsPlanner {

  static final String AUDIO_GROUP = "audio";
  static final String SUBTITLE_GROUP = "subs";
  private static final String AAC_CODECS = "mp4a.40.2";
  static final String MEDIA_PLAYLIST = "playlist.m3u8";
  static final String INIT_SEGMENT = "init.mp4";
  static final String SEGMENT_PATTERN = "segment_%05d.";
  static final String VIDEO_DIR = "video";
  static final String AUDIO_DIR = "audio";
  static final String SUBTITLE_DIR = "sub";

  private HlsPlanner() {}

  public static HlsPlan plan(ProbeResult probe, HlsRequest request) {
    VideoStream source =
        probe.primaryVideo().orElseThrow(() -> new MediaPlanningException("Source has no video stream"));
    SourceTraits traits = SourceTraits.of(source);
    HardwareProfile hardware = request.hardware();
    List<String> warnings = new ArrayList<>();

    List<VideoRendition> video = LadderPlanner.plan(request.ladder(), source, request.codec());
    List<Filter> preprocess = hardware.preprocess(traits);
    List<AudioRendition> audio = selectAudio(probe, request.audio(), warnings);
    Optional<Duration> duration = probe.duration();
    List<SubtitleRendition> subtitles =
        request.subtitles() ? selectSubtitles(probe, duration, warnings) : List.of();

    Requirements requirements = hardware.requirements(request.codec(), traits);
    if (!audio.isEmpty()) {
      requirements = requirements.withEncoder("aac");
    }
    if (!subtitles.isEmpty()) {
      requirements = requirements.withEncoder("webvtt");
    }

    Context ctx = new Context(request, source, preprocess, duration);
    List<PackagingStep> steps = new ArrayList<>(
        switch (request.strategy()) {
          case SINGLE_PASS -> List.of(singlePass(ctx, video, audio));
          case PER_RENDITION -> perRendition(ctx, video, audio);
        });
    for (SubtitleRendition s : subtitles) {
      steps.addAll(subtitleSteps(ctx, s));
    }
    MasterPlaylist master = masterPlaylist(request, video, audio, subtitles);
    steps.add(
        new PackagingStep.WriteFile(
            "master",
            "Write " + HlsPlan.MASTER_PLAYLIST,
            request.outputDirectory().resolve(HlsPlan.MASTER_PLAYLIST),
            PlaylistWriter.write(master),
            steps.stream().map(PackagingStep::id).toList()));

    return new HlsPlan(request, source, duration, video, audio, subtitles, master, requirements, steps, warnings);
  }

  private record Context(HlsRequest request, VideoStream source, List<Filter> preprocess, Optional<Duration> duration) {

    Path dir(VideoRendition v) {
      return request.outputDirectory().resolve(videoPath(v));
    }

    Path dir(AudioRendition a) {
      return request.outputDirectory().resolve(audioPath(a));
    }

    Path dir(SubtitleRendition s) {
      return request.outputDirectory().resolve(subtitlePath(s));
    }

    String sourceLabel() {
      return "0:" + source.index();
    }

    GlobalOptions global() {
      return request.hardware().configureGlobal(GlobalOptions.defaults().withOverwrite(true));
    }

    Input videoInput() {
      return request.hardware().configureInput(Input.of(request.source()));
    }

    Input plainInput() {
      return Input.of(request.source());
    }
  }

  // ---- strategies --------------------------------------------------------------------------------

  /** One FFmpeg process: decode once, split, one HLS output per rendition. */
  private static PackagingStep singlePass(Context ctx, List<VideoRendition> video, List<AudioRendition> audio) {
    List<FilterChain> chains = new ArrayList<>();
    if (video.size() == 1) {
      chains.add(scaledChain(ctx, FilterChain.from(ctx.sourceLabel()), ctx.preprocess(), video.getFirst(), "v0"));
    } else {
      List<String> splitLabels = new ArrayList<>();
      for (int i = 0; i < video.size(); i++) {
        splitLabels.add("s" + i);
      }
      FilterChain head = FilterChain.from(ctx.sourceLabel());
      for (Filter f : ctx.preprocess()) {
        head = head.then(f);
      }
      chains.add(head.then(Filters.split(video.size())).to(splitLabels.toArray(String[]::new)));
      for (int i = 0; i < video.size(); i++) {
        chains.add(scaledChain(ctx, FilterChain.from(splitLabels.get(i)), List.of(), video.get(i), "v" + i));
      }
    }
    FFmpegCommand command =
        FFmpegCommand.create().global(ctx.global()).input(ctx.videoInput()).filterGraph(new FilterGraph(chains));
    List<Path> dirs = new ArrayList<>();
    for (int i = 0; i < video.size(); i++) {
      command = command.output(videoOutput(ctx, video.get(i), "v" + i));
      dirs.add(ctx.dir(video.get(i)));
    }
    for (AudioRendition a : audio) {
      command = command.output(audioOutput(ctx, a));
      dirs.add(ctx.dir(a));
    }
    return new PackagingStep.Encode(
        "encode",
        "Encode " + video.size() + " video and " + audio.size() + " audio renditions in one pass",
        PackagingStep.Kind.VIDEO,
        command,
        dirs,
        ctx.duration(),
        List.of());
  }

  /** One FFmpeg process per rendition: independent steps, run in parallel by the job engine. */
  private static List<PackagingStep> perRendition(Context ctx, List<VideoRendition> video, List<AudioRendition> audio) {
    List<PackagingStep> steps = new ArrayList<>();
    for (VideoRendition v : video) {
      FilterGraph graph = FilterGraph.of(scaledChain(ctx, FilterChain.from(ctx.sourceLabel()), ctx.preprocess(), v, "v"));
      FFmpegCommand command =
          FFmpegCommand.create().global(ctx.global()).input(ctx.videoInput()).filterGraph(graph).output(videoOutput(ctx, v, "v"));
      steps.add(
          new PackagingStep.Encode(
              "video-" + v.name(),
              "Encode video " + v.width() + "x" + v.height() + " @ " + v.bitrateKbps() + " kbps",
              PackagingStep.Kind.VIDEO,
              command,
              List.of(ctx.dir(v)),
              ctx.duration(),
              List.of()));
    }
    for (AudioRendition a : audio) {
      FFmpegCommand command =
          FFmpegCommand.create().global(g -> g.withOverwrite(true)).input(ctx.plainInput()).output(audioOutput(ctx, a));
      steps.add(
          new PackagingStep.Encode(
              "audio-" + a.name(),
              "Encode audio " + a.displayName(),
              PackagingStep.Kind.AUDIO,
              command,
              List.of(ctx.dir(a)),
              ctx.duration(),
              List.of()));
    }
    return steps;
  }

  /** The HLS output of one video rendition, fed by filter label {@code label}. */
  private static Output videoOutput(Context ctx, VideoRendition v, String label) {
    Output output = videoEncoding(Output.to(ctx.dir(v).resolve(MEDIA_PLAYLIST)).mapLabel(label), ctx.request(), v);
    return hls(output, ctx.request(), ctx.dir(v));
  }

  /** The HLS output of one audio track, taken straight from the input. */
  private static Output audioOutput(Context ctx, AudioRendition a) {
    Output output = audioEncoding(Output.to(ctx.dir(a).resolve(MEDIA_PLAYLIST)).map(StreamSpecifier.stream(0, a.streamIndex())), ctx.request().audio());
    return hls(output, ctx.request(), ctx.dir(a));
  }

  private static List<PackagingStep> subtitleSteps(Context ctx, SubtitleRendition s) {
    Path dir = ctx.dir(s);
    String vtt = s.name() + ".vtt";
    FFmpegCommand extract =
        FFmpegCommand.create()
            .global(g -> g.withOverwrite(true))
            .input(ctx.plainInput())
            .output(
                Output.to(dir.resolve(vtt))
                    .map(StreamSpecifier.stream(0, s.streamIndex()))
                    .subtitleCodec("webvtt")
                    .format("webvtt"));
    String encodeId = "subtitle-" + s.name();
    // duration is guaranteed by selectSubtitles
    Duration duration = ctx.duration().orElseThrow();
    return List.of(
        new PackagingStep.Encode(
            encodeId, "Convert subtitles " + s.displayName() + " to WebVTT", PackagingStep.Kind.SUBTITLES, extract, List.of(dir), Optional.of(duration), List.of()),
        new PackagingStep.WriteFile(
            "playlist-" + s.name(),
            "Write subtitle playlist " + s.name(),
            dir.resolve(MEDIA_PLAYLIST),
            PlaylistWriter.write(MediaPlaylist.singleSegment(vtt, duration)),
            List.of(encodeId)));
  }

  // ---- command building blocks ------------------------------------------------------------------

  private static FilterChain scaledChain(
      Context ctx, FilterChain chain, List<Filter> preprocess, VideoRendition v, String outputLabel) {
    FilterChain c = chain;
    for (Filter f : preprocess) {
      c = c.then(f);
    }
    for (Filter f : ctx.request().hardware().scale(v.width(), v.height())) {
      c = c.then(f);
    }
    return c.then(Filters.setSampleAspectRatio("1")).to(outputLabel);
  }

  private static Output videoEncoding(Output output, HlsRequest request, VideoRendition v) {
    HardwareProfile hw = request.hardware();
    Output o = hw.configureEncoder(output, request.codec());
    StreamSpecifier stream = StreamSpecifier.video(0);
    o = o.bitrate(stream, v.bitrateKbps() + "k");
    if (hw.supportsVbv(request.codec())) {
      o = o.maxRate(stream, v.maxRateKbps() + "k").bufferSize(stream, v.bufferSizeKbps() + "k");
    }
    Optional<String> levelOption = hw.levelOption(request.codec());
    if (levelOption.isPresent()) {
      o = o.option(levelOption.get(), stream, v.level().name());
    }
    double segmentSeconds = request.segmentDuration().toMillis() / 1000.0;
    long gop = Math.max(1, Math.round(v.frameRate() * segmentSeconds));
    return o.option("-g:v", Long.toString(gop))
        .option("-force_key_frames:v", "expr:gte(t,n_forced*" + seconds(request.segmentDuration()) + ")");
  }

  private static Output audioEncoding(Output output, AudioSettings audio) {
    return output
        .audioCodec("aac")
        .audioBitrate(audio.bitrateKbps() + "k")
        .audioChannels(audio.channels())
        .audioSampleRate(audio.sampleRate());
  }

  private static Output hls(Output output, HlsRequest request, Path directory) {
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
      o = o.option("-hls_fmp4_init_filename", INIT_SEGMENT);
    }
    return o.option("-hls_segment_filename", FilePaths.argument(directory.resolve(SEGMENT_PATTERN + format.extension())));
  }

  /** Where a rendition lives under the output directory, with {@code /}: also its URI in the master. */
  static String videoPath(VideoRendition v) {
    return VIDEO_DIR + "/" + v.name();
  }

  static String audioPath(AudioRendition a) {
    return AUDIO_DIR + "/" + a.name();
  }

  static String subtitlePath(SubtitleRendition s) {
    return SUBTITLE_DIR + "/" + s.name();
  }

  private static String seconds(Duration duration) {
    return BigDecimal.valueOf(duration.toMillis()).movePointLeft(3).stripTrailingZeros().toPlainString();
  }

  // ---- track selection --------------------------------------------------------------------------

  private static List<AudioRendition> selectAudio(ProbeResult probe, AudioSettings settings, List<String> warnings) {
    List<AudioStream> all = probe.audioStreams();
    Set<String> wanted =
        settings.languages().stream()
            .map(l -> Languages.toRfc5646(l).orElse(l.toLowerCase(Locale.ROOT)))
            .collect(Collectors.toSet());
    List<AudioStream> selected =
        wanted.isEmpty()
            ? all
            : all.stream()
                .filter(a -> a.header().language().flatMap(Languages::toRfc5646).map(wanted::contains).orElse(false))
                .toList();
    if (selected.isEmpty() && !all.isEmpty()) {
      warnings.add("No audio track matches languages " + settings.languages() + "; keeping all " + all.size());
      selected = all;
    }
    int defaultIndex = 0;
    for (int i = 0; i < selected.size(); i++) {
      if (selected.get(i).header().isDefault()) {
        defaultIndex = i;
        break;
      }
    }
    Set<String> names = new HashSet<>();
    Set<String> displayNames = new HashSet<>();
    List<AudioRendition> renditions = new ArrayList<>();
    for (int i = 0; i < selected.size(); i++) {
      AudioStream a = selected.get(i);
      Optional<String> iso3 = a.header().language();
      String display =
          a.header().title().or(() -> iso3.flatMap(Languages::displayName)).orElse("Audio " + (i + 1));
      renditions.add(
          new AudioRendition(
              unique(folderName(iso3).orElse(Integer.toString(i + 1)), names),
              a.index(),
              iso3.flatMap(Languages::toRfc5646),
              uniqueDisplay(display, displayNames),
              i == defaultIndex));
    }
    return renditions;
  }

  private static List<SubtitleRendition> selectSubtitles(
      ProbeResult probe, Optional<Duration> duration, List<String> warnings) {
    List<SubtitleStream> all = probe.subtitleStreams();
    if (all.isEmpty()) {
      return List.of();
    }
    if (duration.isEmpty()) {
      warnings.add("Source duration unknown; subtitles skipped");
      return List.of();
    }
    Set<String> names = new HashSet<>();
    Set<String> displayNames = new HashSet<>();
    List<SubtitleRendition> renditions = new ArrayList<>();
    int ordinal = 0;
    for (SubtitleStream s : all) {
      ordinal++;
      if (!s.isTextBased()) {
        warnings.add(
            "Subtitle stream #" + s.index() + " (" + s.header().codecName().orElse("?")
                + ") is bitmap-based and cannot become WebVTT; skipped");
        continue;
      }
      Optional<String> iso3 = s.header().language();
      boolean forced = s.header().isForced();
      String display =
          s.header().title().or(() -> iso3.flatMap(Languages::displayName)).orElse("Subtitles " + ordinal)
              + (forced ? " (forced)" : "");
      renditions.add(
          new SubtitleRendition(
              unique(folderName(iso3).orElse(Integer.toString(ordinal)) + (forced ? "-forced" : ""), names),
              s.index(),
              iso3.flatMap(Languages::toRfc5646),
              uniqueDisplay(display, displayNames),
              forced));
    }
    return renditions;
  }

  /**
   * The folder of a language: ISO 639-1 ({@code ita} → {@code it}), else the ISO 639-2 tag as
   * found ({@code haw}). Tags that name no language ({@code und}, {@code zxx}, {@code mis},
   * {@code mul}) give none: the track is numbered, like one without a tag.
   */
  private static Optional<String> folderName(Optional<String> language) {
    return language
        .filter(l -> !NO_LANGUAGE.contains(l.strip().toLowerCase(Locale.ROOT)))
        .map(l -> Languages.toRfc5646(l).orElse(l.strip().toLowerCase(Locale.ROOT)));
  }

  private static final Set<String> NO_LANGUAGE = Set.of("und", "zxx", "mis", "mul");

  /** A folder name: safe on every file system, and {@code it-2} for a second {@code it}. */
  private static String unique(String base, Set<String> taken) {
    String safe = base.replaceAll("[^A-Za-z0-9_-]", "_");
    String name = safe;
    for (int n = 2; !taken.add(name); n++) {
      name = safe + "-" + n;
    }
    return name;
  }

  private static String uniqueDisplay(String base, Set<String> taken) {
    String name = base.replace('"', '\'');
    for (int n = 2; !taken.add(name); n++) {
      name = base + " " + n;
    }
    return name;
  }

  // ---- master playlist --------------------------------------------------------------------------

  private static MasterPlaylist masterPlaylist(
      HlsRequest request, List<VideoRendition> video, List<AudioRendition> audio, List<SubtitleRendition> subtitles) {
    List<Rendition> renditions = new ArrayList<>();
    for (AudioRendition a : audio) {
      renditions.add(
          Rendition.audio(AUDIO_GROUP, a.displayName(), a.language(), a.isDefault(), request.audio().channels(),
              audioPath(a) + "/" + MEDIA_PLAYLIST));
    }
    for (SubtitleRendition s : subtitles) {
      renditions.add(
          Rendition.subtitles(SUBTITLE_GROUP, s.displayName(), s.language(), false, s.forced(),
              subtitlePath(s) + "/" + MEDIA_PLAYLIST));
    }
    boolean vbv = request.hardware().supportsVbv(request.codec());
    long audioBps = audio.isEmpty() ? 0 : request.audio().bitrateKbps() * 1000L;
    List<VariantStream> variants = new ArrayList<>();
    for (VideoRendition v : video) {
      // Without VBV the peak is unbounded; 120 % of the target is an estimate.
      long peakVideoBps = (vbv ? v.maxRateKbps() : Math.round(v.bitrateKbps() * 1.2)) * 1000L;
      List<String> codecs = new ArrayList<>(List.of(v.level().codecs()));
      if (!audio.isEmpty()) {
        codecs.add(AAC_CODECS);
      }
      variants.add(
          new VariantStream(
              videoPath(v) + "/" + MEDIA_PLAYLIST,
              peakVideoBps + audioBps,
              OptionalLong.of(v.bitrateKbps() * 1000L + audioBps),
              codecs,
              Optional.of(new VariantStream.Resolution(v.width(), v.height())),
              OptionalDouble.of(v.frameRate()),
              audio.isEmpty() ? Optional.empty() : Optional.of(AUDIO_GROUP),
              subtitles.isEmpty() ? Optional.empty() : Optional.of(SUBTITLE_GROUP)));
    }
    int version = request.segmentFormat() == SegmentFormat.FMP4 ? 7 : 6;
    return new MasterPlaylist(version, true, renditions, variants);
  }
}
