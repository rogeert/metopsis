package com.metopsis.engine.jobfile;

import com.metopsis.engine.JobSpec;
import com.metopsis.engine.RetryPolicy;
import com.metopsis.engine.jobfile.JobFile.After;
import com.metopsis.engine.jobfile.JobFile.Defaults;
import com.metopsis.engine.jobfile.JobFile.JobDefinition;
import com.metopsis.engine.jobfile.JobFile.TaskDefinition;
import com.metopsis.engine.jobfile.internal.Interpolator;
import com.metopsis.engine.jobfile.internal.Obj;
import com.metopsis.engine.jobfile.internal.Paths;
import com.metopsis.engine.jobfile.internal.Problems;
import com.metopsis.core.media.EncoderSpeed;
import com.metopsis.core.media.VideoCodec;
import com.metopsis.core.media.extract.StreamExtraction;
import com.metopsis.core.media.hardware.Cpu;
import com.metopsis.core.media.hardware.HardwareProfile;
import com.metopsis.core.media.hardware.Nvenc;
import com.metopsis.core.media.hardware.Qsv;
import com.metopsis.core.media.hardware.Vaapi;
import com.metopsis.core.media.hardware.VideoToolbox;
import com.metopsis.core.media.ladder.Ladder;
import com.metopsis.core.media.ladder.Rung;
import com.metopsis.core.media.packaging.AudioSettings;
import com.metopsis.core.media.packaging.HlsContent;
import com.metopsis.core.media.packaging.PackagingStrategy;
import com.metopsis.core.media.packaging.SegmentFormat;
import com.metopsis.core.media.packaging.TrackOptions;
import com.metopsis.core.media.packaging.TrackPicks;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.Set;
import java.util.function.Function;
import java.util.regex.Pattern;
import org.snakeyaml.engine.v2.api.Load;
import org.snakeyaml.engine.v2.api.LoadSettings;
import org.snakeyaml.engine.v2.exceptions.YamlEngineException;
import org.snakeyaml.engine.v2.schema.CoreSchema;

/**
 * Parses {@code metopsis/v1} job files.
 *
 * <ul>
 *   <li>YAML 1.2 core schema: {@code no} is a string, not {@code false}; only maps, lists and
 *       scalars are ever constructed.
 *   <li>Strict: unknown keys are errors, with a "did you mean" hint.
 *   <li>Every problem is reported at once, each with its path ({@code jobs[1].task.codec}).
 *   <li>{@code ${var}} from {@code vars:} or {@link #withVariable overrides}, {@code ${env:NAME}}
 *       from the environment.
 *   <li>Relative paths resolve against the job file's directory.
 * </ul>
 */
public final class JobFileParser {

  private static final List<String> TASK_TYPES = List.of("ffmpeg", "hls", "hls-audio", "hls-subtitles", "extract", "thumbnails");
  private static final Pattern ID = Pattern.compile("[A-Za-z0-9][A-Za-z0-9_.-]*");
  private static final Map<String, Rung> NAMED_RUNGS = new LinkedHashMap<>();

  static {
    Ladder.uhd().rungs().forEach(r -> NAMED_RUNGS.put(r.name(), r));
  }

  private final Path baseDirectory;
  private final Map<String, String> overrides;
  private final Function<String, String> environment;

  private JobFileParser(Path baseDirectory, Map<String, String> overrides, Function<String, String> environment) {
    this.baseDirectory = baseDirectory;
    this.overrides = Map.copyOf(overrides);
    this.environment = environment;
  }

  /** Relative paths resolve against {@code baseDirectory}. */
  public static JobFileParser relativeTo(Path baseDirectory) {
    return new JobFileParser(baseDirectory.toAbsolutePath(), Map.of(), System::getenv);
  }

  /** Overrides (or adds) a variable, like {@code --set name=value}. */
  public JobFileParser withVariable(String name, String value) {
    Map<String, String> copy = new HashMap<>(overrides);
    copy.put(name, value);
    return new JobFileParser(baseDirectory, copy, environment);
  }

  /** Replaces the environment lookup (tests). */
  public JobFileParser withEnvironment(Function<String, String> value) {
    return new JobFileParser(baseDirectory, overrides, value);
  }

  /** Parses a file; relative paths inside resolve against the file's directory. */
  public static JobFile parseFile(Path file, Map<String, String> variables) throws IOException {
    JobFileParser parser = relativeTo(Objects.requireNonNullElse(file.toAbsolutePath().getParent(), Path.of(".")));
    for (Map.Entry<String, String> v : variables.entrySet()) {
      parser = parser.withVariable(v.getKey(), v.getValue());
    }
    return parser.parse(Files.readString(file, StandardCharsets.UTF_8), file.getFileName().toString());
  }

  /** @throws JobFileException listing every problem */
  public JobFile parse(String text, String label) {
    Problems problems = new Problems();
    Object tree;
    try {
      LoadSettings settings =
          LoadSettings.builder()
              .setLabel(label)
              .setSchema(new CoreSchema())
              .setAllowDuplicateKeys(false)
              .setMaxAliasesForCollections(50)
              .build();
      tree = new Load(settings).loadFromString(text);
    } catch (YamlEngineException e) {
      String hint =
          text.contains("${") && String.valueOf(e.getMessage()).contains("flow")
              ? "\nHint: inside { } or [ ] (flow style) quote values that contain ${...}, e.g. input: \"${in}/movie.mkv\""
              : "";
      throw JobFileException.of("", "invalid YAML: " + e.getMessage() + hint);
    }
    Obj root = Obj.of(tree, "", problems).orElseThrow(() -> new JobFileException(List.of(new Problem("", "the document must be a mapping"))));

    // variables first: they may use the environment, nothing else
    Interpolator envOnly = new Interpolator(Map.of(), environment, problems);
    Map<String, String> variables = new HashMap<>();
    root.stringMap("vars").forEach((k, v) -> variables.put(k, envOnly.resolveString(v, Paths.child("vars", k))));
    variables.putAll(overrides);
    Map<String, Object> resolved = new LinkedHashMap<>();
    Interpolator interpolator = new Interpolator(variables, environment, problems);
    for (String key : List.of("apiVersion", "kind", "group", "defaults", "jobs")) {
      root.raw(key).ifPresent(v -> resolved.put(key, interpolator.resolve(v, key)));
    }
    root.allowOnly("apiVersion", "kind", "group", "vars", "defaults", "jobs");
    Obj doc = Obj.of(resolved, "", problems).orElseThrow();

    doc.requiredString("apiVersion").filter(v -> !v.equals(JobFile.API_VERSION))
        .ifPresent(v -> problems.add("apiVersion", "unsupported '" + v + "'; expected " + JobFile.API_VERSION));
    doc.requiredString("kind").filter(v -> !v.equals(JobFile.KIND))
        .ifPresent(v -> problems.add("kind", "unsupported '" + v + "'; expected " + JobFile.KIND));
    Optional<String> group = doc.string("group");
    Defaults defaults = defaults(doc.object("defaults"), problems);

    List<Object> rawJobs = doc.list("jobs");
    if (rawJobs.isEmpty()) {
      problems.add("jobs", "at least one job is required");
    }
    List<JobDefinition> jobs = new ArrayList<>();
    Set<String> ids = new HashSet<>();
    for (int i = 0; i < rawJobs.size(); i++) {
      String path = Paths.index("jobs", i);
      Obj.of(rawJobs.get(i), path, problems).flatMap(o -> job(o, defaults, ids)).ifPresent(jobs::add);
    }
    for (int i = 0; i < jobs.size(); i++) {
      JobDefinition job = jobs.get(i);
      for (String dep : job.dependsOn()) {
        if (dep.equals(job.id())) {
          problems.add("jobs[" + job.id() + "].dependsOn", "a job cannot depend on itself");
        } else if (!ids.contains(dep)) {
          String hint = com.metopsis.engine.jobfile.internal.Suggest.closest(dep, ids).map(s -> "; did you mean '" + s + "'?").orElse("");
          problems.add("jobs[" + job.id() + "].dependsOn", "unknown job '" + dep + "'" + hint);
        }
      }
    }
    problems.throwIfAny();
    return new JobFile(group, defaults, jobs);
  }

  // ---- sections --------------------------------------------------------------------------------

  private Defaults defaults(Optional<Obj> section, Problems problems) {
    if (section.isEmpty()) {
      return new Defaults(JobSpec.DEFAULT_PRIORITY, Optional.empty(), RetryPolicy.none(), Optional.empty(), Map.of(), Optional.empty(), List.of());
    }
    Obj d = section.get().allowOnly("priority", "pool", "retry", "timeout", "labels", "startAt", "after");
    return new Defaults(
        d.integer("priority", 0, 1000).orElse(JobSpec.DEFAULT_PRIORITY),
        d.string("pool"),
        retry(d, "retry").orElse(RetryPolicy.none()),
        d.duration("timeout"),
        d.stringMap("labels"),
        startAt(d),
        after(d));
  }

  private Optional<JobDefinition> job(Obj j, Defaults defaults, Set<String> ids) {
    Problems problems = j.problems();
    j.allowOnly("id", "name", "dependsOn", "priority", "pool", "retry", "timeout", "labels", "startAt", "after", "task");
    Optional<String> id = j.requiredString("id");
    id.ifPresent(v -> {
      if (!ID.matcher(v).matches()) {
        problems.add(j.path("id"), "'" + v + "' must start with a letter or digit and contain only letters, digits, '_', '.', '-'");
      } else if (!ids.add(v)) {
        problems.add(j.path("id"), "duplicate id '" + v + "'");
      }
    });
    Map<String, String> labels = new HashMap<>(defaults.labels());
    labels.putAll(j.stringMap("labels"));
    Optional<TaskDefinition> task = j.object("task").flatMap(this::task);
    if (!j.has("task")) {
      problems.add(j.path("task"), "is required");
    }
    Optional<Instant> startAt = startAt(j).or(defaults::startAt);
    List<String> dependsOn = j.stringList("dependsOn");
    // the batch's after: its jobs that wait for nothing in the file wait for those, so all of it does
    List<After> after = new ArrayList<>(after(j));
    if (dependsOn.isEmpty()) {
      defaults.after().stream().filter(a -> !after.contains(a)).forEach(after::add);
    }
    if (id.isEmpty() || task.isEmpty()) {
      return Optional.empty();
    }
    return Optional.of(
        new JobDefinition(
            id.get(),
            j.string("name").orElse(id.get()),
            dependsOn,
            j.integer("priority", 0, 1000).orElse(defaults.priority()),
            j.string("pool").or(defaults::pool),
            retry(j, "retry").orElse(defaults.retry()),
            j.duration("timeout").or(defaults::timeout),
            labels,
            task.get(),
            startAt,
            after));
  }

  /**
   * {@code startAt}: an ISO date and time, with an offset ({@code 2026-12-08T02:00:00+01:00}, what
   * the UI writes) or without one, in the server's time zone ({@code 2026-12-08T02:00}).
   */
  private Optional<Instant> startAt(Obj o) {
    return o.string("startAt").flatMap(text -> {
      String t = text.strip();
      try {
        return Optional.of(OffsetDateTime.parse(t).toInstant());
      } catch (DateTimeParseException e) {
        try {
          return Optional.of(LocalDateTime.parse(t).atZone(ZoneId.systemDefault()).toInstant());
        } catch (DateTimeParseException e2) {
          o.problems().add(o.path("startAt"), "expected a date and time such as 2026-12-08T02:00 or 2026-12-08T02:00:00+01:00, found '" + t + "'");
          return Optional.empty();
        }
      }
    });
  }

  /** {@code after}: jobs of earlier batches, as {@code { group, job }} or a job id. */
  private static List<After> after(Obj o) {
    List<After> out = new ArrayList<>();
    if (!o.has("after")) {
      return out;
    }
    if (!(o.raw("after").orElse(null) instanceof List<?> items)) {
      o.problems().add(o.path("after"), "expected a list: - { group: <batch>, job: <id in its file> }, or - <job id>");
      return out;
    }
    String at = o.path("after");
    for (int i = 0; i < items.size(); i++) {
      Object item = items.get(i);
      String here = Paths.index(at, i);
      if (item instanceof String id) {
        out.add(new After.ById(id.strip()));
      } else if (item instanceof Map<?, ?>) {
        Obj ref = Obj.of(item, here, o.problems()).orElseThrow().allowOnly("group", "job");
        Optional<String> group = ref.requiredString("group");
        Optional<String> job = ref.requiredString("job");
        if (group.isPresent() && job.isPresent()) {
          out.add(new After.ByKey(group.get(), job.get()));
        }
      } else {
        o.problems().add(here, "expected { group: <batch>, job: <id in its file> } or a job id");
      }
    }
    return out;
  }

  private Optional<TaskDefinition> task(Obj t) {
    Optional<String> type = t.requiredString("type");
    if (type.isEmpty()) {
      return Optional.empty();
    }
    return switch (type.get()) {
      case "ffmpeg" -> ffmpeg(t.allowOnly("type", "args", "createDirectories", "mediaDuration"));
      case "hls" -> hls(t.allowOnly("type", "input", "output", "video", "ladder", "codec", "hardware", "strategy",
          "segmentDuration", "segmentFormat", "audio", "subtitles"));
      case "hls-audio" -> hlsTracks(t.allowOnly("type", "input", "output", "track", "languages", "language", "name", "title",
          "default", "replace", "bitrate", "channels", "sampleRate", "segmentDuration", "segmentFormat"), HlsContent.AUDIO);
      case "hls-subtitles" -> hlsTracks(t.allowOnly("type", "input", "output", "track", "languages", "language", "name", "title",
          "default", "forced", "replace"), HlsContent.SUBTITLES);
      case "extract" -> extract(t.allowOnly("type", "input", "output", "stream", "codec", "bitrate"));
      case "thumbnails" -> thumbnails(t.allowOnly("type", "input", "output", "every", "width"));
      default -> {
        t.problems().add(t.path("type"), "unknown task type '" + type.get() + "'; expected one of " + TASK_TYPES);
        yield Optional.empty();
      }
    };
  }

  private Optional<TaskDefinition> ffmpeg(Obj t) {
    List<String> args = t.stringList("args");
    if (args.isEmpty()) {
      t.problems().add(t.path("args"), "is required: the arguments after 'ffmpeg', as a list");
      return Optional.empty();
    }
    if (args.getFirst().endsWith("ffmpeg")) {
      t.problems().add(Paths.index(t.path("args"), 0), "leave out the ffmpeg executable; it is located by Metopsis");
    }
    List<Path> dirs = t.stringList("createDirectories").stream().map(this::path).toList();
    return Optional.of(new TaskDefinition.Ffmpeg(args, dirs, t.duration("mediaDuration"), baseDirectory));
  }

  private Optional<TaskDefinition> hls(Obj t) {
    Optional<Path> input = t.requiredString("input").map(this::path);
    Optional<Path> output = t.requiredString("output").map(this::path);
    Ladder ladder = ladder(t).orElse(Ladder.standard());
    VideoCodec codec = t.enumValue("codec", VideoCodec.class, Map.of("avc", VideoCodec.H264, "h265", VideoCodec.HEVC)).orElse(VideoCodec.H264);
    HardwareProfile hardware = hardware(t).orElse(HardwareProfile.cpu());
    PackagingStrategy strategy = t.enumValue("strategy", PackagingStrategy.class, Map.of()).orElse(PackagingStrategy.SINGLE_PASS);
    Duration segment = t.duration("segmentDuration").orElse(Duration.ofSeconds(6));
    SegmentFormat format = t.enumValue("segmentFormat", SegmentFormat.class, Map.of("ts", SegmentFormat.MPEG_TS, "cmaf", SegmentFormat.FMP4)).orElse(SegmentFormat.FMP4);
    AudioSettings audio = AudioSettings.defaults();
    TrackPicks picks = TrackPicks.none();
    Set<HlsContent> contents = EnumSet.noneOf(HlsContent.class);
    // video: true/false, or { track: 2 } for one video track of several
    if (t.raw("video").orElse(null) instanceof Map<?, ?>) {
      contents.add(HlsContent.VIDEO);
      Obj v = t.object("video").orElseThrow().allowOnly("track");
      if (!v.has("track")) {
        t.problems().add(v.path("track"), "is required: the video track to package (1 is the first)");
      }
      Optional<Integer> track = v.integer("track", 1, 99);
      if (track.isPresent()) {
        picks = picks.withVideo(track.get());
      }
    } else if (t.bool("video").orElse(true)) {
      contents.add(HlsContent.VIDEO);
    }
    // audio: a mapping of settings, or false for a package without audio
    if (t.raw("audio").orElse(null) instanceof Boolean keep) {
      if (keep) {
        contents.add(HlsContent.AUDIO);
      }
    } else {
      contents.add(HlsContent.AUDIO);
      Optional<Obj> a = t.object("audio");
      if (a.isPresent()) {
        Obj o = a.get().allowOnly("tracks", "languages", "bitrate", "channels", "sampleRate");
        List<Integer> tracks = o.positions("tracks");
        if (!tracks.isEmpty() && o.has("languages")) {
          t.problems().add(o.path("tracks"), "choose audio by track or by language, not both");
        } else {
          picks = picks.withAudio(tracks);
        }
        audio = audioSettings(o, Set.copyOf(o.stringList("languages")));
      }
    }
    // subtitles: true/false, or { tracks: [1, 3] }
    if (t.raw("subtitles").orElse(null) instanceof Map<?, ?>) {
      contents.add(HlsContent.SUBTITLES);
      Obj s = t.object("subtitles").orElseThrow().allowOnly("tracks");
      List<Integer> tracks = s.positions("tracks");
      if (tracks.isEmpty()) {
        t.problems().add(s.path("tracks"), "is required: the subtitle tracks to package (1 is the first), or subtitles: false");
      }
      picks = picks.withSubtitles(tracks);
    } else if (t.bool("subtitles").orElse(true)) {
      contents.add(HlsContent.SUBTITLES);
    }
    if (!contents.contains(HlsContent.VIDEO) && !contents.contains(HlsContent.AUDIO)) {
      t.problems().add(t.path("video"),
          "a package needs video or audio; to add subtitles to an existing package, use type: hls-subtitles");
    }
    if (!contents.contains(HlsContent.VIDEO)) {
      for (String key : List.of("ladder", "codec", "hardware")) {
        if (t.has(key)) {
          t.problems().add(t.path(key), "has no effect with video: false");
        }
      }
    }
    if (segment.compareTo(Duration.ofSeconds(1)) < 0) {
      t.problems().add(t.path("segmentDuration"), "must be at least 1s");
    }
    if (format == SegmentFormat.MPEG_TS && codec != VideoCodec.H264 && contents.contains(HlsContent.VIDEO)) {
      t.problems().add(t.path("segmentFormat"), codec + " in HLS requires fmp4 segments");
    }
    if (input.isEmpty() || output.isEmpty() || contents.isEmpty()) {
      return Optional.empty();
    }
    return Optional.of(new TaskDefinition.Hls(
        input.get(), output.get(), ladder, codec, hardware, strategy, segment, format, audio, contents, picks));
  }

  private static AudioSettings audioSettings(Obj o, Set<String> languages) {
    AudioSettings defaults = AudioSettings.defaults();
    return new AudioSettings(
        o.integer("bitrate", 16, 1024).orElse(defaults.bitrateKbps()),
        o.integer("channels", 1, 8).orElse(defaults.channels()),
        o.integer("sampleRate", 8_000, 192_000).orElse(defaults.sampleRate()),
        languages);
  }

  private static final Pattern LANGUAGE = Pattern.compile("[A-Za-z]{2,3}");
  private static final Pattern FOLDER = Pattern.compile("[A-Za-z0-9_-]+");

  /** hls-audio and hls-subtitles: tracks of {@code input} added to the package in {@code output}. */
  private Optional<TaskDefinition> hlsTracks(Obj t, HlsContent content) {
    Optional<Path> input = t.requiredString("input").map(this::path);
    Optional<Path> output = t.requiredString("output").map(this::path);
    TrackOptions tracks = TrackOptions.defaults();
    Optional<Integer> track = t.integer("track", 1, 99);
    List<String> languages = t.stringList("languages");
    if (track.isPresent() && !languages.isEmpty()) {
      t.problems().add(t.path("languages"), "choose tracks by position (track) or by language (languages), not both");
    } else if (track.isPresent()) {
      tracks = tracks.withTrack(track.get());
    }
    Optional<String> language = t.string("language");
    if (language.isPresent()) {
      if (LANGUAGE.matcher(language.get()).matches()) {
        tracks = tracks.withLanguage(language.get().toLowerCase(Locale.ROOT));
      } else {
        t.problems().add(t.path("language"), "an ISO 639 code: ita, it, eng, ...");
      }
    }
    Optional<String> name = t.string("name");
    if (name.isPresent()) {
      if (FOLDER.matcher(name.get()).matches()) {
        tracks = tracks.withName(name.get());
      } else {
        t.problems().add(t.path("name"), "a folder name: letters, digits, - and _ only");
      }
    }
    Optional<String> title = t.string("title");
    if (title.isPresent() && title.get().contains("\"")) {
      t.problems().add(t.path("title"), "cannot contain '\"' (it is quoted in the playlist)");
    } else if (title.isPresent()) {
      tracks = tracks.withTitle(title.get());
    }
    tracks = tracks.withDefault(t.bool("default").orElse(false)).withForced(t.bool("forced").orElse(false));
    AudioSettings audio = AudioSettings.defaults();
    if (content == HlsContent.AUDIO) {
      audio = audioSettings(t, track.isPresent() ? Set.of() : Set.copyOf(languages));
    } else if (track.isEmpty()) {
      tracks = tracks.withLanguages(Set.copyOf(languages));
    }
    Duration segment = t.duration("segmentDuration").orElse(Duration.ofSeconds(6));
    if (segment.compareTo(Duration.ofSeconds(1)) < 0) {
      t.problems().add(t.path("segmentDuration"), "must be at least 1s");
    }
    SegmentFormat format = t.enumValue("segmentFormat", SegmentFormat.class, Map.of("ts", SegmentFormat.MPEG_TS, "cmaf", SegmentFormat.FMP4)).orElse(SegmentFormat.FMP4);
    if (input.isEmpty() || output.isEmpty()) {
      return Optional.empty();
    }
    return Optional.of(
        new TaskDefinition.HlsTracks(input.get(), output.get(), content, audio, tracks, segment, format, t.bool("replace").orElse(false)));
  }

  private Optional<TaskDefinition> extract(Obj t) {
    Optional<Path> input = t.requiredString("input").map(this::path);
    Optional<Path> output = t.requiredString("output").map(this::path);
    if (!t.has("stream")) {
      t.problems().add(t.path("stream"), "is required: the stream's index, as metopsis probe lists it");
    }
    Optional<Integer> stream = t.integer("stream", 0, 9999);
    StreamExtraction.Codec codec = t.enumValue("codec", StreamExtraction.Codec.class, Map.of()).orElse(StreamExtraction.Codec.COPY);
    Optional<Integer> bitrate = t.integer("bitrate", 16, 1024);
    if (bitrate.isPresent() && codec != StreamExtraction.Codec.AAC) {
      t.problems().add(t.path("bitrate"), "needs codec: aac (a copy keeps the source's bitrate)");
      bitrate = Optional.empty();
    }
    if (input.isEmpty() || output.isEmpty() || stream.isEmpty()) {
      return Optional.empty();
    }
    return Optional.of(new TaskDefinition.Extract(
        input.get(), output.get(), stream.get(), codec, bitrate.map(OptionalInt::of).orElse(OptionalInt.empty())));
  }

  private Optional<TaskDefinition> thumbnails(Obj t) {
    Optional<Path> input = t.requiredString("input").map(this::path);
    Optional<Path> output = t.requiredString("output").map(this::path);
    Duration every = t.duration("every").orElse(Duration.ofSeconds(10));
    if (every.isZero()) {
      t.problems().add(t.path("every"), "must be positive");
    }
    int width = t.integer("width", 16, 7680).orElse(320);
    if (input.isEmpty() || output.isEmpty()) {
      return Optional.empty();
    }
    return Optional.of(new TaskDefinition.Thumbnails(input.get(), output.get(), every, width));
  }

  // ---- values ----------------------------------------------------------------------------------

  private Optional<RetryPolicy> retry(Obj parent, String key) {
    Optional<Object> raw = parent.raw(key);
    if (raw.isEmpty()) {
      return Optional.empty();
    }
    if (raw.get() instanceof Number) {
      return parent.integer(key, 1, 100).map(RetryPolicy::attempts);
    }
    return parent.object(key).map(o -> {
      o.allowOnly("attempts", "backoff", "maxBackoff", "multiplier");
      RetryPolicy base = RetryPolicy.attempts(o.integer("attempts", 1, 100).orElse(1));
      Duration backoff = o.duration("backoff").orElse(base.initialBackoff());
      Duration max = o.duration("maxBackoff").orElse(base.maxBackoff().compareTo(backoff) < 0 ? backoff : base.maxBackoff());
      double multiplier = o.raw("multiplier").filter(Number.class::isInstance).map(n -> ((Number) n).doubleValue()).orElse(base.multiplier());
      if (multiplier < 1) {
        o.problems().add(o.path("multiplier"), "must be >= 1");
        multiplier = 1;
      }
      return new RetryPolicy(base.maxAttempts(), backoff, multiplier, max);
    });
  }

  private Optional<Ladder> ladder(Obj t) {
    Optional<Object> raw = t.raw("ladder");
    if (raw.isEmpty()) {
      return Optional.empty();
    }
    if (raw.get() instanceof String name) {
      return switch (name.toLowerCase(Locale.ROOT)) {
        case "standard" -> Optional.of(Ladder.standard());
        case "uhd" -> Optional.of(Ladder.uhd());
        default -> {
          t.problems().add(t.path("ladder"), "unknown ladder '" + name + "'; use standard, uhd or a list of rungs");
          yield Optional.empty();
        }
      };
    }
    List<Object> items = t.list("ladder");
    List<Rung> rungs = new ArrayList<>();
    for (int i = 0; i < items.size(); i++) {
      String path = Paths.index(t.path("ladder"), i);
      Object item = items.get(i);
      if (item instanceof String name) {
        Rung rung = NAMED_RUNGS.get(name.toLowerCase(Locale.ROOT));
        if (rung == null) {
          t.problems().add(path, "unknown rung '" + name + "'; known: " + NAMED_RUNGS.keySet() + ", or {name, width, height, bitrate}");
        } else {
          rungs.add(rung);
        }
      } else {
        Obj.of(item, path, t.problems()).ifPresent(o -> {
          o.allowOnly("name", "width", "height", "bitrate");
          Optional<String> name = o.requiredString("name");
          Optional<Integer> w = o.integer("width", 2, 16384);
          Optional<Integer> h = o.integer("height", 2, 16384);
          Optional<Integer> br = o.integer("bitrate", 50, 200_000);
          if (!o.has("width")) o.problems().add(o.path("width"), "is required");
          if (!o.has("height")) o.problems().add(o.path("height"), "is required");
          if (!o.has("bitrate")) o.problems().add(o.path("bitrate"), "is required (H.264 kbps at full size)");
          if (name.isPresent() && w.isPresent() && h.isPresent() && br.isPresent()) {
            rungs.add(new Rung(name.get(), w.get(), h.get(), br.get()));
          }
        });
      }
    }
    if (rungs.isEmpty()) {
      if (items.isEmpty()) {
        t.problems().add(t.path("ladder"), "needs at least one rung");
      }
      return Optional.empty();
    }
    return Optional.of(new Ladder(rungs));
  }

  private Optional<HardwareProfile> hardware(Obj t) {
    Optional<Object> raw = t.raw("hardware");
    if (raw.isEmpty()) {
      return Optional.empty();
    }
    Map<String, Object> spec = new LinkedHashMap<>();
    if (raw.get() instanceof String type) {
      spec.put("type", type);
    } else if (raw.get() instanceof Map<?, ?> m) {
      m.forEach((k, v) -> spec.put(String.valueOf(k), v));
    } else {
      t.problems().add(t.path("hardware"), "expected cpu, nvenc, vaapi, qsv, videotoolbox or a mapping with 'type'");
      return Optional.empty();
    }
    Obj h = Obj.of(spec, t.path("hardware"), t.problems()).orElseThrow();
    EncoderSpeed speed = h.enumValue("speed", EncoderSpeed.class, Map.of()).orElse(EncoderSpeed.BALANCED);
    Optional<String> type = h.requiredString("type");
    if (type.isEmpty()) {
      return Optional.empty();
    }
    return switch (type.get().toLowerCase(Locale.ROOT)) {
      case "cpu" -> {
        h.allowOnly("type", "speed");
        yield Optional.of(new Cpu(speed));
      }
      case "nvenc", "cuda" -> {
        h.allowOnly("type", "speed", "device", "zeroCopy");
        yield Optional.of(new Nvenc(h.integer("device", 0, 63).orElse(0), speed, h.bool("zeroCopy").orElse(true)));
      }
      case "vaapi" -> {
        h.allowOnly("type", "speed", "device");
        yield Optional.of(new Vaapi(h.string("device").orElse(Vaapi.DEFAULT_DEVICE), speed));
      }
      case "qsv" -> {
        h.allowOnly("type", "speed");
        yield Optional.of(new Qsv(speed));
      }
      case "videotoolbox" -> {
        h.allowOnly("type", "speed");
        yield Optional.of(new VideoToolbox(speed));
      }
      default -> {
        h.problems().add(h.path("type"), "unknown hardware '" + type.get() + "'; expected cpu, nvenc, vaapi, qsv or videotoolbox");
        yield Optional.empty();
      }
    };
  }

  private Path path(String text) {
    String expanded = text.startsWith("~/") ? System.getProperty("user.home") + text.substring(1) : text;
    return baseDirectory.resolve(expanded).normalize();
  }
}
