package com.metopsis.engine.jobfile;

import com.metopsis.engine.jobfile.JobFile.TaskDefinition;
import com.metopsis.engine.jobfile.internal.YamlNode;
import com.metopsis.core.media.VideoCodec;
import com.metopsis.core.media.hardware.HardwareProfile;
import com.metopsis.core.media.ladder.Ladder;
import com.metopsis.core.media.packaging.AudioSettings;
import com.metopsis.core.media.packaging.HlsContent;
import com.metopsis.core.media.packaging.PackagingStrategy;
import com.metopsis.core.media.packaging.SegmentFormat;
import com.metopsis.core.media.packaging.TrackPicks;
import java.nio.file.Path;
import java.time.Duration;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * {@code type: hls}, a new package. {@code video}, {@code audio} and {@code subtitles} each say
 * whether the package has that kind, and may pick its tracks.
 */
final class HlsReader implements TaskReader {

  @Override
  public Optional<TaskDefinition> read(YamlNode task, FilePaths paths) {
    YamlNode t =
        task.allowOnly("type", "input", "output", "video", "ladder", "codec", "hardware", "strategy",
            "segmentDuration", "segmentFormat", "audio", "subtitles", "encryption");
    Optional<Path> input = t.requiredString("input").map(paths::resolve);
    Optional<Path> output = t.requiredString("output").map(paths::resolve);
    Ladder ladder = HlsValues.ladder(t).orElse(Ladder.standard());
    VideoCodec codec = t.enumValue("codec", VideoCodec.class, Map.of("avc", VideoCodec.H264, "h265", VideoCodec.HEVC)).orElse(VideoCodec.H264);
    HardwareProfile hardware = HlsValues.hardware(t).orElse(HardwareProfile.cpu());
    PackagingStrategy strategy = t.enumValue("strategy", PackagingStrategy.class, Map.of()).orElse(PackagingStrategy.SINGLE_PASS);
    Duration segment = HlsValues.segmentDuration(t);
    SegmentFormat format = HlsValues.segmentFormat(t);
    Contents contents = new Contents();
    video(t, contents);
    audio(t, contents);
    subtitles(t, contents);
    Set<HlsContent> kinds = contents.kinds;
    if (!kinds.contains(HlsContent.VIDEO) && !kinds.contains(HlsContent.AUDIO)) {
      t.problems().add(t.path("video"),
          "a package needs video or audio; to add subtitles to an existing package, use type: hls-subtitles");
    }
    if (!kinds.contains(HlsContent.VIDEO)) {
      for (String key : List.of("ladder", "codec", "hardware")) {
        if (t.has(key)) {
          t.problems().add(t.path(key), "has no effect with video: false");
        }
      }
    }
    HlsValues.checkSegmentDuration(t, segment);
    if (format == SegmentFormat.MPEG_TS && codec != VideoCodec.H264 && kinds.contains(HlsContent.VIDEO)) {
      t.problems().add(t.path("segmentFormat"), codec + " in HLS requires fmp4 segments");
    }
    boolean encrypted = encryption(t);
    if (input.isEmpty() || output.isEmpty() || kinds.isEmpty()) {
      return Optional.empty();
    }
    return Optional.of(new TaskDefinition.Hls(
        input.get(), output.get(), ladder, codec, hardware, strategy, segment, format, contents.audio, kinds, contents.picks, encrypted));
  }

  /** {@code encryption}: {@code aes-128}, or {@code none} (the default). */
  private static boolean encryption(YamlNode t) {
    Optional<String> value = t.string("encryption");
    if (value.isEmpty() || value.get().equals("none")) {
      return false;
    }
    if (!value.get().equals("aes-128")) {
      t.problems().add(t.path("encryption"), "aes-128 or none");
      return false;
    }
    return true;
  }

  /** What the three keys add up to. */
  private static final class Contents {
    final Set<HlsContent> kinds = EnumSet.noneOf(HlsContent.class);
    AudioSettings audio = AudioSettings.defaults();
    TrackPicks picks = TrackPicks.none();
  }

  /** {@code video}: true/false, or {@code { track: 2 }} for one video track of several. */
  private static void video(YamlNode t, Contents contents) {
    if (t.raw("video").orElse(null) instanceof Map<?, ?>) {
      contents.kinds.add(HlsContent.VIDEO);
      YamlNode v = t.object("video").orElseThrow().allowOnly("track");
      if (!v.has("track")) {
        t.problems().add(v.path("track"), "is required: the video track to package (1 is the first)");
      }
      v.integer("track", 1, 99).ifPresent(track -> contents.picks = contents.picks.withVideo(track));
    } else if (t.bool("video").orElse(true)) {
      contents.kinds.add(HlsContent.VIDEO);
    }
  }

  /** {@code audio}: a mapping of settings, or false for a package without audio. */
  private static void audio(YamlNode t, Contents contents) {
    if (t.raw("audio").orElse(null) instanceof Boolean keep) {
      if (keep) {
        contents.kinds.add(HlsContent.AUDIO);
      }
      return;
    }
    contents.kinds.add(HlsContent.AUDIO);
    Optional<YamlNode> a = t.object("audio");
    if (a.isPresent()) {
      YamlNode o = a.get().allowOnly("tracks", "languages", "bitrate", "channels", "sampleRate");
      List<Integer> tracks = o.positions("tracks");
      if (!tracks.isEmpty() && o.has("languages")) {
        t.problems().add(o.path("tracks"), "choose audio by track or by language, not both");
      } else {
        contents.picks = contents.picks.withAudio(tracks);
      }
      contents.audio = HlsValues.audioSettings(o, Set.copyOf(o.stringList("languages")));
    }
  }

  /** {@code subtitles}: true/false, or {@code { tracks: [1, 3] }}. */
  private static void subtitles(YamlNode t, Contents contents) {
    if (t.raw("subtitles").orElse(null) instanceof Map<?, ?>) {
      contents.kinds.add(HlsContent.SUBTITLES);
      YamlNode s = t.object("subtitles").orElseThrow().allowOnly("tracks");
      List<Integer> tracks = s.positions("tracks");
      if (tracks.isEmpty()) {
        t.problems().add(s.path("tracks"), "is required: the subtitle tracks to package (1 is the first), or subtitles: false");
      }
      contents.picks = contents.picks.withSubtitles(tracks);
    } else if (t.bool("subtitles").orElse(true)) {
      contents.kinds.add(HlsContent.SUBTITLES);
    }
  }
}
