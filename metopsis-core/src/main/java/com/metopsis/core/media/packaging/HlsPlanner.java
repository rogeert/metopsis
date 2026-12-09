package com.metopsis.core.media.packaging;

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
import com.metopsis.core.probe.StreamInfo;
import com.metopsis.core.probe.SubtitleStream;
import com.metopsis.core.probe.VideoStream;
import com.metopsis.core.hls.MasterPlaylist;
import com.metopsis.core.hls.MasterUpdate;
import com.metopsis.core.hls.MediaPlaylist;
import com.metopsis.core.hls.PlaylistWriter;
import com.metopsis.core.hls.Rendition;
import com.metopsis.core.hls.VariantStream;
import com.metopsis.core.media.MediaPlanningException;
import com.metopsis.core.media.Requirements;
import com.metopsis.core.media.hardware.HardwareProfile;
import com.metopsis.core.media.hardware.SourceTraits;
import com.metopsis.core.media.internal.Languages;
import com.metopsis.core.media.ladder.LadderPlanner;
import com.metopsis.core.media.ladder.VideoRendition;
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

  /** The WebVTT file of a subtitle rendition: {@code sub/it/it.vtt}, named after its folder. */
  static String vttName(String renditionName) {
    return renditionName + ".vtt";
  }

  private HlsPlanner() {}

  public static HlsPlan plan(ProbeResult probe, HlsRequest request) {
    HardwareProfile hardware = request.hardware();
    List<String> warnings = new ArrayList<>();
    Optional<Duration> duration = probe.duration();
    boolean merge = request.master() == MasterMode.MERGE;

    Optional<VideoStream> source = Optional.empty();
    List<VideoRendition> video = List.of();
    List<Filter> preprocess = List.of();
    Requirements requirements = Requirements.none();
    if (request.includes(HlsContent.VIDEO)) {
      VideoStream v = selectVideo(probe, request.picks());
      SourceTraits traits = SourceTraits.of(v);
      source = Optional.of(v);
      video = LadderPlanner.plan(request.ladder(), v, request.codec());
      preprocess = hardware.preprocess(traits);
      requirements = hardware.requirements(request.codec(), traits);
    }
    List<AudioRendition> audio = request.includes(HlsContent.AUDIO) ? selectAudio(probe, request, warnings) : List.of();
    List<SubtitleRendition> subtitles =
        request.includes(HlsContent.SUBTITLES) ? selectSubtitles(probe, request, duration, warnings) : List.of();
    if (audio.isEmpty() && subtitles.isEmpty() && video.isEmpty()) {
      throw new MediaPlanningException("Nothing to package: the source has no " + wanted(request));
    }
    if (!merge && video.isEmpty() && audio.isEmpty()) {
      throw new MediaPlanningException("The source has no audio track: an audio-only package needs one");
    }
    if (!audio.isEmpty()) {
      requirements = requirements.withEncoder("aac");
    }
    if (!subtitles.isEmpty()) {
      requirements = requirements.withEncoder("webvtt");
    }

    Context ctx = new Context(request, source, preprocess, duration);
    List<PackagingStep> steps = new ArrayList<>();
    if (!video.isEmpty() || !audio.isEmpty()) {
      steps.addAll(
          switch (request.strategy()) {
            case SINGLE_PASS -> List.of(singlePass(ctx, video, audio));
            case PER_RENDITION -> perRendition(ctx, video, audio);
          });
    }
    for (SubtitleRendition s : subtitles) {
      steps.addAll(subtitleSteps(ctx, s));
    }
    List<String> before = steps.stream().map(PackagingStep::id).toList();
    Path masterPath = request.outputDirectory().resolve(HlsPlan.MASTER_PLAYLIST);
    Optional<MasterPlaylist> master = Optional.empty();
    if (merge) {
      steps.add(
          new PackagingStep.UpdateMaster(
              "master", "Add " + describe(audio, subtitles) + " to " + HlsPlan.MASTER_PLAYLIST, masterPath,
              masterUpdates(request, audio, subtitles), before));
    } else {
      MasterPlaylist written = masterPlaylist(request, video, audio, subtitles);
      master = Optional.of(written);
      steps.add(new PackagingStep.WriteFile("master", "Write " + HlsPlan.MASTER_PLAYLIST, masterPath, PlaylistWriter.write(written), before));
    }
    return new HlsPlan(request, source, duration, video, audio, subtitles, master, requirements, steps, warnings);
  }

  private static String wanted(HlsRequest request) {
    List<String> kinds = new ArrayList<>();
    if (request.includes(HlsContent.AUDIO)) {
      kinds.add("audio track");
    }
    if (request.includes(HlsContent.SUBTITLES)) {
      kinds.add("text subtitle track");
    }
    return String.join(" or ", kinds);
  }

  private static String describe(List<AudioRendition> audio, List<SubtitleRendition> subtitles) {
    List<String> parts = new ArrayList<>();
    audio.forEach(a -> parts.add("audio/" + a.name()));
    subtitles.forEach(s -> parts.add("sub/" + s.name()));
    return String.join(", ", parts);
  }

  private record Context(HlsRequest request, Optional<VideoStream> source, List<Filter> preprocess, Optional<Duration> duration) {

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
      return "0:" + source.orElseThrow().index();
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
    if (video.isEmpty()) {
      FFmpegCommand command = FFmpegCommand.create().global(g -> g.withOverwrite(true)).input(ctx.plainInput());
      List<Path> dirs = new ArrayList<>();
      for (AudioRendition a : audio) {
        command = command.output(audioOutput(ctx, a));
        dirs.add(ctx.dir(a));
      }
      return new PackagingStep.Encode(
          "encode", "Encode " + audio.size() + " audio " + (audio.size() == 1 ? "rendition" : "renditions") + " in one pass",
          PackagingStep.Kind.AUDIO, command, dirs, ctx.duration(), List.of());
    }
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
    String vtt = vttName(s.name());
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
    if (ctx.request().master() == MasterMode.MERGE) {
      // the playlist is written with the merge, timed to the package: see MasterPlaylistFiles
      return List.of(
          new PackagingStep.Encode(
              encodeId, "Convert subtitles " + s.displayName() + " to WebVTT", PackagingStep.Kind.SUBTITLES, extract, List.of(dir),
              ctx.duration(), List.of()));
    }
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

  /** The picked video track, else the first one; cover art is not a video track. */
  private static VideoStream selectVideo(ProbeResult probe, TrackPicks picks) {
    if (picks.video().isPresent()) {
      List<VideoStream> real = probe.videoStreams().stream().filter(v -> !v.isAttachedPicture()).toList();
      return nth(real, picks.video().getAsInt(), "video");
    }
    return probe.primaryVideo().orElseThrow(() -> new MediaPlanningException("Source has no video stream"));
  }

  /** The tracks at {@code positions}, in source order. */
  private static <T> List<T> picked(List<T> streams, List<Integer> positions, String kind) {
    return positions.stream().sorted().map(p -> nth(streams, p, kind)).toList();
  }

  private static List<AudioRendition> selectAudio(ProbeResult probe, HlsRequest request, List<String> warnings) {
    List<AudioStream> all = probe.audioStreams();
    TrackOptions options = request.tracks();
    AudioSettings settings = request.audio();
    boolean packagesVideo = request.includes(HlsContent.VIDEO);
    List<AudioStream> selected;
    if (options.track().isPresent()) {
      selected = List.of(nth(all, options.track().getAsInt(), "audio"));
    } else if (!request.picks().audio().isEmpty()) {
      selected = picked(all, request.picks().audio(), "audio");
    } else {
      Set<String> wanted = rfc5646(settings.languages());
      selected =
          wanted.isEmpty()
              ? all
              : all.stream().filter(a -> a.header().language().flatMap(Languages::toRfc5646).map(wanted::contains).orElse(false)).toList();
      if (selected.isEmpty() && !all.isEmpty()) {
        if (!packagesVideo) {
          // audio is all this request is for: keeping other languages would be a surprise
          throw new MediaPlanningException("No audio track matches languages " + sorted(settings.languages()) + "; the source has " + languagesOf(all));
        }
        warnings.add("No audio track matches languages " + settings.languages() + "; keeping all " + all.size());
        selected = all;
      }
    }
    if (selected.isEmpty() && !packagesVideo) {
      throw new MediaPlanningException("The source has no audio track");
    }
    requireOneIfDescribed(options, selected.size(), "audio");
    boolean merge = request.master() == MasterMode.MERGE;
    // merging: a track is the default only when asked (or when the group has none, see MasterUpdate)
    int defaultIndex = options.makeDefault() ? 0 : merge ? -1 : sourceDefault(selected);
    Set<String> names = new HashSet<>();
    Set<String> displayNames = new HashSet<>();
    List<AudioRendition> renditions = new ArrayList<>();
    for (int i = 0; i < selected.size(); i++) {
      AudioStream a = selected.get(i);
      Optional<String> iso = options.language().or(() -> a.header().language());
      int ordinal = i + 1;
      String display =
          options.title()
              // a language set here overrides the source's labels, its title included
              .or(() -> options.language().isPresent() ? Optional.empty() : a.header().title())
              .or(() -> iso.flatMap(Languages::displayName))
              .orElse("Audio " + ordinal);
      String folder = options.name().orElseGet(() -> languageFolder(iso).orElse(Integer.toString(ordinal)));
      renditions.add(
          new AudioRendition(
              unique(folder, names), a.index(), iso.flatMap(Languages::toRfc5646), uniqueDisplay(display, displayNames), i == defaultIndex));
    }
    return renditions;
  }

  private static int sourceDefault(List<AudioStream> selected) {
    for (int i = 0; i < selected.size(); i++) {
      if (selected.get(i).header().isDefault()) {
        return i;
      }
    }
    return 0;
  }

  private static List<SubtitleRendition> selectSubtitles(
      ProbeResult probe, HlsRequest request, Optional<Duration> duration, List<String> warnings) {
    List<SubtitleStream> all = probe.subtitleStreams();
    TrackOptions options = request.tracks();
    // subtitles only: a source without usable subtitles is a mistake, not something to skip
    boolean only = request.contents().equals(Set.of(HlsContent.SUBTITLES));
    List<SubtitleStream> candidates;
    if (options.track().isPresent()) {
      SubtitleStream chosen = nth(all, options.track().getAsInt(), "subtitle");
      if (!chosen.isTextBased()) {
        throw new MediaPlanningException(
            "Subtitle track " + options.track().getAsInt() + " (" + chosen.header().codecName().orElse("?")
                + ") is bitmap-based and cannot become WebVTT");
      }
      candidates = List.of(chosen);
    } else if (!request.picks().subtitles().isEmpty()) {
      candidates = picked(all, request.picks().subtitles(), "subtitle");
      for (SubtitleStream s : candidates) {
        if (!s.isTextBased()) {
          throw new MediaPlanningException(
              "Subtitle track " + (all.indexOf(s) + 1) + " (" + s.header().codecName().orElse("?") + ") is bitmap-based and cannot become WebVTT");
        }
      }
    } else {
      Set<String> wanted = rfc5646(options.languages());
      candidates =
          wanted.isEmpty()
              ? all
              : all.stream().filter(s -> s.header().language().flatMap(Languages::toRfc5646).map(wanted::contains).orElse(false)).toList();
      if (candidates.isEmpty() && only) {
        throw new MediaPlanningException(
            all.isEmpty()
                ? "The source has no subtitle track"
                : "No subtitle track matches languages " + sorted(options.languages()) + "; the source has " + languagesOf(all));
      }
    }
    if (candidates.isEmpty()) {
      return List.of();
    }
    // merging, the subtitle playlist takes the package's duration when it is written (an .srt has none)
    if (duration.isEmpty() && request.master() == MasterMode.WRITE) {
      warnings.add("Source duration unknown; subtitles skipped");
      return List.of();
    }
    List<SubtitleStream> text = new ArrayList<>();
    for (SubtitleStream s : candidates) {
      if (s.isTextBased()) {
        text.add(s);
      } else {
        warnings.add(
            "Subtitle stream #" + s.index() + " (" + s.header().codecName().orElse("?")
                + ") is bitmap-based and cannot become WebVTT; skipped");
      }
    }
    if (text.isEmpty() && only) {
      throw new MediaPlanningException("No text subtitle track: bitmap subtitles (PGS, DVD) cannot become WebVTT");
    }
    requireOneIfDescribed(options, text.size(), "subtitle");
    Set<String> names = new HashSet<>();
    Set<String> displayNames = new HashSet<>();
    List<SubtitleRendition> renditions = new ArrayList<>();
    for (int i = 0; i < text.size(); i++) {
      SubtitleStream s = text.get(i);
      int ordinal = all.indexOf(s) + 1;
      Optional<String> iso = options.language().or(() -> s.header().language());
      boolean forced = options.forced() || s.header().isForced();
      String display =
          options.title()
              .or(() -> options.language().isPresent() ? Optional.empty() : s.header().title())
              .or(() -> iso.flatMap(Languages::displayName))
              .orElse("Subtitles " + ordinal)
              + (forced && options.title().isEmpty() ? " (forced)" : "");
      String folder = options.name().orElseGet(() -> languageFolder(iso).orElse(Integer.toString(ordinal)) + (forced ? "-forced" : ""));
      renditions.add(
          new SubtitleRendition(
              unique(folder, names), s.index(), iso.flatMap(Languages::toRfc5646), uniqueDisplay(display, displayNames), forced,
              options.makeDefault() && i == 0));
    }
    return renditions;
  }

  private static <T> T nth(List<T> streams, int position, String kind) {
    if (position > streams.size()) {
      throw new MediaPlanningException(
          "The source has " + streams.size() + " " + kind + (streams.size() == 1 ? " track" : " tracks") + "; track " + position + " does not exist");
    }
    return streams.get(position - 1);
  }

  private static void requireOneIfDescribed(TrackOptions options, int selected, String kind) {
    if (options.describesOneTrack() && selected != 1) {
      throw new MediaPlanningException(
          "language, name, title and forced describe one track, and " + selected + " " + kind
              + " tracks are selected: choose one with 'track'");
    }
  }

  private static Set<String> rfc5646(Set<String> languages) {
    return languages.stream().map(l -> Languages.toRfc5646(l).orElse(l.toLowerCase(Locale.ROOT))).collect(Collectors.toSet());
  }

  private static List<String> sorted(Set<String> values) {
    return values.stream().sorted().toList();
  }

  private static String languagesOf(List<? extends StreamInfo> streams) {
    return streams.stream().map(s -> s.header().language().orElse("und")).toList().toString();
  }

  /**
   * The folder of a language: ISO 639-1 ({@code ita} → {@code it}), else the ISO 639-2 tag as
   * found ({@code haw}). Tags that name no language ({@code und}, {@code zxx}, {@code mis},
   * {@code mul}) give none: the track is numbered, like one without a tag.
   */
  public static Optional<String> languageFolder(Optional<String> language) {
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
          Rendition.subtitles(SUBTITLE_GROUP, s.displayName(), s.language(), s.isDefault(), s.forced(),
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
    if (video.isEmpty()) {
      // an audio-only package: one variant, the default track, switching language through the group
      AudioRendition main = audio.stream().filter(AudioRendition::isDefault).findFirst().orElse(audio.getFirst());
      variants.add(
          new VariantStream(
              audioPath(main) + "/" + MEDIA_PLAYLIST,
              audioBps,
              OptionalLong.of(audioBps),
              List.of(AAC_CODECS),
              Optional.empty(),
              OptionalDouble.empty(),
              Optional.of(AUDIO_GROUP),
              subtitles.isEmpty() ? Optional.empty() : Optional.of(SUBTITLE_GROUP)));
    }
    return new MasterPlaylist(version(request), true, renditions, variants);
  }

  private static int version(HlsRequest request) {
    return request.segmentFormat() == SegmentFormat.FMP4 ? 7 : 6;
  }

  /** What a {@link MasterMode#MERGE} plan adds to the package's master. */
  private static List<MasterUpdate> masterUpdates(
      HlsRequest request, List<AudioRendition> audio, List<SubtitleRendition> subtitles) {
    List<MasterUpdate> updates = new ArrayList<>();
    long audioBps = request.audio().bitrateKbps() * 1000L;
    for (AudioRendition a : audio) {
      updates.add(
          new MasterUpdate(
              Rendition.audio(AUDIO_GROUP, a.displayName(), a.language(), a.isDefault(), request.audio().channels(),
                  audioPath(a) + "/" + MEDIA_PLAYLIST),
              List.of(AAC_CODECS),
              audioBps,
              version(request)));
    }
    for (SubtitleRendition s : subtitles) {
      updates.add(
          new MasterUpdate(
              Rendition.subtitles(SUBTITLE_GROUP, s.displayName(), s.language(), s.isDefault(), s.forced(),
                  subtitlePath(s) + "/" + MEDIA_PLAYLIST),
              List.of(),
              0,
              3));
    }
    return updates;
  }
}
