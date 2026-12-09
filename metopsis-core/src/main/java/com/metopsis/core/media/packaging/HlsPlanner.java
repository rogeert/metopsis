package com.metopsis.core.media.packaging;

import com.metopsis.core.filter.Filter;
import com.metopsis.core.hls.MasterPlaylist;
import com.metopsis.core.media.MediaPlanningException;
import com.metopsis.core.media.Requirements;
import com.metopsis.core.media.hardware.SourceTraits;
import com.metopsis.core.media.ladder.LadderPlanner;
import com.metopsis.core.media.ladder.VideoRendition;
import com.metopsis.core.probe.ProbeResult;
import com.metopsis.core.probe.VideoStream;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * Turns a probed source and an {@link HlsRequest} into an {@link HlsPlan}. Pure: no I/O, no
 * processes; everything it decides is visible in the plan.
 *
 * <p>A facade over the collaborators that each decide one thing: the ladder ({@link
 * LadderPlanner}), the tracks ({@link AudioSelector}, {@link SubtitleSelector}), the processes
 * ({@link EncodingStrategy} over {@link RenditionCommands}), the files ({@link PackageLayout}) and
 * the master playlist ({@link MasterMode}, {@link MasterComposer}).
 */
public final class HlsPlanner {

  /** The id of the {@link PackagingStep.WriteKey} step of an encrypted plan. */
  public static final String KEY_STEP = "key";
  /** The id of the {@link PackagingStep.EncryptSegments} step of an encrypted plan. */
  public static final String ENCRYPT_STEP = "encrypt";

  private HlsPlanner() {}

  public static HlsPlan plan(ProbeResult probe, HlsRequest request) {
    List<String> warnings = new ArrayList<>();
    Optional<Duration> duration = probe.duration();

    Optional<VideoStream> source = Optional.empty();
    List<VideoRendition> video = List.of();
    List<Filter> preprocess = List.of();
    Requirements requirements = Requirements.none();
    if (request.includes(HlsContent.VIDEO)) {
      VideoStream v = selectVideo(probe, request.picks());
      SourceTraits traits = SourceTraits.of(v);
      source = Optional.of(v);
      video = LadderPlanner.plan(request.ladder(), v, request.codec());
      preprocess = request.hardware().preprocess(traits);
      requirements = request.hardware().requirements(request.codec(), traits);
    }
    List<AudioRendition> audio = request.includes(HlsContent.AUDIO) ? new AudioSelector(request, warnings).select(probe) : List.of();
    List<SubtitleRendition> subtitles =
        request.includes(HlsContent.SUBTITLES) ? new SubtitleSelector(request, duration, warnings).select(probe) : List.of();
    Renditions renditions = new Renditions(video, audio, subtitles);
    requirePackageable(request, renditions);
    if (!audio.isEmpty()) {
      requirements = requirements.withEncoder("aac");
    }
    if (!subtitles.isEmpty()) {
      requirements = requirements.withEncoder("webvtt");
    }

    PackageLayout layout = new PackageLayout(request.outputDirectory());
    RenditionCommands commands = new RenditionCommands(request, layout, source, preprocess, duration);
    List<PackagingStep> steps = new ArrayList<>();
    if (renditions.hasMedia()) {
      List<PackagingStep> encodes = EncodingStrategy.of(request.strategy()).steps(commands, video, audio);
      if (request.encryption().isPresent()) {
        steps.add(keyStep(request));
        encodes = encodes.stream().map(HlsPlanner::afterKey).toList();
        steps.addAll(encodes);
        steps.add(encryptStep(request, layout, renditions, encodes));
      } else {
        steps.addAll(encodes);
      }
    }
    subtitles.forEach(s -> steps.addAll(commands.subtitleSteps(s)));
    List<String> everything = steps.stream().map(PackagingStep::id).toList();
    PackagingStep master = request.master().masterStep(new MasterComposer(request), layout, renditions, everything);
    steps.add(master);
    Optional<MasterPlaylist> written = master instanceof PackagingStep.WriteMaster w ? Optional.of(w.playlist()) : Optional.empty();
    return new HlsPlan(request, source, duration, video, audio, subtitles, written, requirements, steps, warnings);
  }

  private static PackagingStep keyStep(HlsRequest request) {
    HlsEncryption encryption = request.encryption().orElseThrow();
    boolean existing = request.master() == MasterMode.MERGE;
    String description = (existing ? "Check the package's key " : "Make the content key ") + encryption.kid();
    return new PackagingStep.WriteKey(KEY_STEP, description, encryption, existing, List.of());
  }

  private static PackagingStep encryptStep(HlsRequest request, PackageLayout layout, Renditions renditions, List<PackagingStep> encodes) {
    List<Path> dirs = new ArrayList<>();
    renditions.video().forEach(v -> dirs.add(layout.dir(v)));
    renditions.audio().forEach(a -> dirs.add(layout.dir(a)));
    List<String> after = new ArrayList<>(List.of(KEY_STEP));
    encodes.forEach(e -> after.add(e.id()));
    return new PackagingStep.EncryptSegments(
        ENCRYPT_STEP, "Encrypt " + dirs.size() + (dirs.size() == 1 ? " rendition" : " renditions") + " with AES-128",
        request.encryption().orElseThrow(), dirs, after);
  }

  private static PackagingStep afterKey(PackagingStep step) {
    if (!(step instanceof PackagingStep.Encode e)) {
      return step;
    }
    List<String> after = new ArrayList<>(e.dependsOn());
    after.add(KEY_STEP);
    return new PackagingStep.Encode(e.id(), e.description(), e.kind(), e.command(), e.directories(), e.mediaDuration(), after);
  }

  /**
   * The folder of a language: ISO 639-1 ({@code ita} → {@code it}), else the ISO 639-2 tag as
   * found ({@code haw}). Tags that name no language ({@code und}, {@code zxx}, {@code mis},
   * {@code mul}) give none: the track is numbered, like one without a tag.
   */
  public static Optional<String> languageFolder(Optional<String> language) {
    return TrackSelector.languageFolder(language);
  }

  private static void requirePackageable(HlsRequest request, Renditions renditions) {
    if (renditions.isEmpty()) {
      throw new MediaPlanningException("Nothing to package: the source has no " + wanted(request));
    }
    if (request.master() == MasterMode.WRITE && !renditions.hasMedia()) {
      throw new MediaPlanningException("The source has no audio track: an audio-only package needs one");
    }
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

  /** The picked video track, else the first one; cover art is not a video track. */
  private static VideoStream selectVideo(ProbeResult probe, TrackPicks picks) {
    if (picks.video().isEmpty()) {
      return probe.primaryVideo().orElseThrow(() -> new MediaPlanningException("Source has no video stream"));
    }
    List<VideoStream> real = probe.videoStreams().stream().filter(v -> !v.isAttachedPicture()).toList();
    int position = picks.video().getAsInt();
    if (position > real.size()) {
      throw new MediaPlanningException(
          "The source has " + real.size() + " video" + (real.size() == 1 ? " track" : " tracks") + "; track " + position + " does not exist");
    }
    return real.get(position - 1);
  }
}
