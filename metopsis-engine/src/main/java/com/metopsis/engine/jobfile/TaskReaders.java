package com.metopsis.engine.jobfile;

import com.metopsis.engine.jobfile.JobFile.TaskDefinition;
import com.metopsis.engine.jobfile.internal.Paths;
import com.metopsis.engine.jobfile.internal.YamlNode;
import com.metopsis.core.media.extract.StreamExtraction;
import com.metopsis.core.media.packaging.HlsContent;
import java.nio.file.Path;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalInt;

/** The task types of {@code metopsis/v1}, each read by its own {@link TaskReader}. */
final class TaskReaders {

  private static final Map<String, TaskReader> READERS = new LinkedHashMap<>();

  static {
    READERS.put("ffmpeg", TaskReaders::ffmpeg);
    READERS.put("hls", new HlsReader());
    READERS.put("hls-audio", new HlsTracksReader(HlsContent.AUDIO));
    READERS.put("hls-subtitles", new HlsTracksReader(HlsContent.SUBTITLES));
    READERS.put("extract", TaskReaders::extract);
    READERS.put("thumbnails", TaskReaders::thumbnails);
  }

  private TaskReaders() {}

  static Optional<TaskDefinition> read(YamlNode t, TaskReader.FilePaths paths) {
    Optional<String> type = t.requiredString("type");
    if (type.isEmpty()) {
      return Optional.empty();
    }
    TaskReader reader = READERS.get(type.get());
    if (reader == null) {
      t.problems().add(t.path("type"), "unknown task type '" + type.get() + "'; expected one of " + List.copyOf(READERS.keySet()));
      return Optional.empty();
    }
    return reader.read(t, paths);
  }

  /** A raw FFmpeg invocation: the arguments after {@code ffmpeg}. */
  private static Optional<TaskDefinition> ffmpeg(YamlNode task, TaskReader.FilePaths paths) {
    YamlNode t = task.allowOnly("type", "args", "createDirectories", "mediaDuration");
    List<String> args = t.stringList("args");
    if (args.isEmpty()) {
      t.problems().add(t.path("args"), "is required: the arguments after 'ffmpeg', as a list");
      return Optional.empty();
    }
    if (args.getFirst().endsWith("ffmpeg")) {
      t.problems().add(Paths.index(t.path("args"), 0), "leave out the ffmpeg executable; it is located by Metopsis");
    }
    List<Path> dirs = t.stringList("createDirectories").stream().map(paths::resolve).toList();
    return Optional.of(new TaskDefinition.Ffmpeg(args, dirs, t.duration("mediaDuration"), paths.baseDirectory()));
  }

  /** One stream of a source to a file of its own. */
  private static Optional<TaskDefinition> extract(YamlNode task, TaskReader.FilePaths paths) {
    YamlNode t = task.allowOnly("type", "input", "output", "stream", "codec", "bitrate");
    Optional<Path> input = t.requiredString("input").map(paths::resolve);
    Optional<Path> output = t.requiredString("output").map(paths::resolve);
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

  /** One JPEG every {@code every}. */
  private static Optional<TaskDefinition> thumbnails(YamlNode task, TaskReader.FilePaths paths) {
    YamlNode t = task.allowOnly("type", "input", "output", "every", "width");
    Optional<Path> input = t.requiredString("input").map(paths::resolve);
    Optional<Path> output = t.requiredString("output").map(paths::resolve);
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
}
