package com.metopsis.core.media.packaging;

import com.metopsis.core.media.VideoCodec;
import com.metopsis.core.media.hardware.HardwareProfile;
import com.metopsis.core.media.ladder.Ladder;
import java.nio.file.Path;
import java.time.Duration;
import java.util.EnumSet;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;

/**
 * What to package. Start from {@link #of(Path, Path)} (a new package: video, audio, subtitles) or
 * from {@link #addTracks(Path, Path, HlsContent)} (audio or subtitles added to an existing one),
 * and adjust:
 *
 * <pre>{@code
 * HlsRequest.of(source, outputDir)
 *     .withHardware(HardwareProfile.nvenc())
 *     .withCodec(VideoCodec.HEVC)
 *     .withAudio(AudioSettings.defaults().withLanguages("ita", "eng"));
 *
 * HlsRequest.addTracks(dub, packageDir, HlsContent.AUDIO)
 *     .withTrackOptions(TrackOptions.defaults().withLanguage("ita").withDefault(true));
 * }</pre>
 *
 * <p>{@code source} and {@code outputDirectory} are made absolute and normalized here, so every
 * path derived from them (playlists, segment patterns, subtitle files) is consistent no matter how
 * the caller spelled them. This reads only the working directory, never the file system, so
 * planning stays pure.
 *
 * @param contents what is packaged from the source. A new package ({@link MasterMode#WRITE}) needs
 *     video or audio, since its master lists variants; merging ({@link MasterMode#MERGE}) adds
 *     audio or subtitles only
 * @param segmentDuration target segment length; key frames are forced on these boundaries
 * @param master write a new {@code master.m3u8}, or add to the existing one
 * @param tracks how audio-only and subtitles-only requests choose and label their tracks
 * @param picks exactly which tracks a new package takes, by kind (see {@link TrackPicks})
 * @param encryption AES-128 for the audio and video segments; a merge into an encrypted package
 *     must use the package's key
 */
public record HlsRequest(
    Path source,
    Path outputDirectory,
    Ladder ladder,
    VideoCodec codec,
    HardwareProfile hardware,
    AudioSettings audio,
    Set<HlsContent> contents,
    Duration segmentDuration,
    SegmentFormat segmentFormat,
    PackagingStrategy strategy,
    MasterMode master,
    TrackOptions tracks,
    TrackPicks picks,
    Optional<HlsEncryption> encryption) {

  public HlsRequest {
    Objects.requireNonNull(source, "source");
    Objects.requireNonNull(outputDirectory, "outputDirectory");
    Objects.requireNonNull(ladder, "ladder");
    Objects.requireNonNull(codec, "codec");
    Objects.requireNonNull(hardware, "hardware");
    Objects.requireNonNull(audio, "audio");
    Objects.requireNonNull(segmentDuration, "segmentDuration");
    Objects.requireNonNull(segmentFormat, "segmentFormat");
    Objects.requireNonNull(strategy, "strategy");
    Objects.requireNonNull(master, "master");
    Objects.requireNonNull(tracks, "tracks");
    Objects.requireNonNull(picks, "picks");
    Objects.requireNonNull(encryption, "encryption");
    contents = contents.isEmpty() ? Set.of() : Set.copyOf(EnumSet.copyOf(contents));
    source = source.toAbsolutePath().normalize();
    outputDirectory = outputDirectory.toAbsolutePath().normalize();
    if (contents.isEmpty()) {
      throw new IllegalArgumentException("Nothing to package: choose video, audio or subtitles");
    }
    if (master == MasterMode.WRITE && !contents.contains(HlsContent.VIDEO) && !contents.contains(HlsContent.AUDIO)) {
      throw new IllegalArgumentException(
          "A new package needs video or audio: players start from a variant. To add subtitles to a package, merge them into its master");
    }
    if (master == MasterMode.MERGE && contents.contains(HlsContent.VIDEO)) {
      throw new IllegalArgumentException("Merging adds audio or subtitles to a package; video renditions make a new package");
    }
    if (tracks.describesOneTrack() || tracks.track().isPresent() || !tracks.languages().isEmpty()) {
      if (contents.size() != 1 || contents.contains(HlsContent.VIDEO)) {
        throw new IllegalArgumentException("Track options apply to a request for audio only or subtitles only");
      }
    }
    if (!picks.isEmpty() && master == MasterMode.MERGE) {
      throw new IllegalArgumentException("Track picks choose what a new package takes; a merge picks its track with track options");
    }
    if (picks.video().isPresent() && !contents.contains(HlsContent.VIDEO)) {
      throw new IllegalArgumentException("A video track is picked, but the package has no video");
    }
    if (!picks.audio().isEmpty() && !contents.contains(HlsContent.AUDIO)) {
      throw new IllegalArgumentException("Audio tracks are picked, but the package has no audio");
    }
    if (!picks.subtitles().isEmpty() && !contents.contains(HlsContent.SUBTITLES)) {
      throw new IllegalArgumentException("Subtitle tracks are picked, but the package has no subtitles");
    }
    if (!picks.audio().isEmpty() && !audio.languages().isEmpty()) {
      throw new IllegalArgumentException("Choose audio by track or by language, not both");
    }
    if (segmentDuration.compareTo(Duration.ofSeconds(1)) < 0) {
      throw new IllegalArgumentException("segmentDuration must be at least 1 s");
    }
    if (contents.contains(HlsContent.VIDEO) && segmentFormat == SegmentFormat.MPEG_TS && codec != VideoCodec.H264) {
      throw new IllegalArgumentException(codec + " in HLS requires fMP4 segments");
    }
  }

  /** A new package: standard ladder, H.264, CPU, all audio, subtitles, 6 s fMP4 segments, single pass. */
  public static HlsRequest of(Path source, Path outputDirectory) {
    return new HlsRequest(
        source,
        outputDirectory,
        Ladder.standard(),
        VideoCodec.H264,
        HardwareProfile.cpu(),
        AudioSettings.defaults(),
        EnumSet.allOf(HlsContent.class),
        Duration.ofSeconds(6),
        SegmentFormat.FMP4,
        PackagingStrategy.SINGLE_PASS,
        MasterMode.WRITE,
        TrackOptions.defaults(),
        TrackPicks.none(),
        Optional.empty());
  }

  /**
   * Audio or subtitles from {@code source} added to the package in {@code packageDirectory}: its
   * {@code master.m3u8} gains the renditions when the plan runs.
   */
  public static HlsRequest addTracks(Path source, Path packageDirectory, HlsContent content) {
    if (content == HlsContent.VIDEO) {
      throw new IllegalArgumentException("Only audio or subtitles can be added to a package");
    }
    return of(source, packageDirectory).toBuilder().contents(Set.of(content)).master(MasterMode.MERGE).build();
  }

  public boolean includes(HlsContent content) {
    return contents.contains(content);
  }

  /** Whether text subtitle tracks are exported as WebVTT renditions. */
  public boolean subtitles() {
    return includes(HlsContent.SUBTITLES);
  }

  public HlsRequest withLadder(Ladder value) {
    return toBuilder().ladder(value).build();
  }

  public HlsRequest withCodec(VideoCodec value) {
    return toBuilder().codec(value).build();
  }

  public HlsRequest withHardware(HardwareProfile value) {
    return toBuilder().hardware(value).build();
  }

  public HlsRequest withAudio(AudioSettings value) {
    return toBuilder().audio(value).build();
  }

  public HlsRequest withContents(Set<HlsContent> value) {
    return toBuilder().contents(value).build();
  }

  /** Adds or removes subtitles from what is packaged. */
  public HlsRequest withSubtitles(boolean value) {
    return with(HlsContent.SUBTITLES, value);
  }

  /** Adds or removes the video ladder from what is packaged: without it, an audio-only package. */
  public HlsRequest withVideo(boolean value) {
    return with(HlsContent.VIDEO, value);
  }

  private HlsRequest with(HlsContent content, boolean value) {
    EnumSet<HlsContent> next = contents.isEmpty() ? EnumSet.noneOf(HlsContent.class) : EnumSet.copyOf(contents);
    if (value) {
      next.add(content);
    } else {
      next.remove(content);
    }
    return withContents(next);
  }

  public HlsRequest withSegmentDuration(Duration value) {
    return toBuilder().segmentDuration(value).build();
  }

  public HlsRequest withSegmentFormat(SegmentFormat value) {
    return toBuilder().segmentFormat(value).build();
  }

  public HlsRequest withStrategy(PackagingStrategy value) {
    return toBuilder().strategy(value).build();
  }

  public HlsRequest withMaster(MasterMode value) {
    return toBuilder().master(value).build();
  }

  public HlsRequest withTrackOptions(TrackOptions value) {
    return toBuilder().tracks(value).build();
  }

  public HlsRequest withPicks(TrackPicks value) {
    return toBuilder().picks(value).build();
  }

  /** Encrypt the audio and video segments with AES-128. */
  public HlsRequest withEncryption(HlsEncryption value) {
    return toBuilder().encryption(Optional.of(value)).build();
  }

  /** A builder holding this request's values, to change several at once. */
  public Builder toBuilder() {
    return new Builder(this);
  }

  /** Collects changes to a request; {@link #build()} validates them together, so values that are only valid in combination can be set in any order. */
  public static final class Builder {
    private Path source;
    private Path outputDirectory;
    private Ladder ladder;
    private VideoCodec codec;
    private HardwareProfile hardware;
    private AudioSettings audio;
    private Set<HlsContent> contents;
    private Duration segmentDuration;
    private SegmentFormat segmentFormat;
    private PackagingStrategy strategy;
    private MasterMode master;
    private TrackOptions tracks;
    private TrackPicks picks;
    private Optional<HlsEncryption> encryption;

    private Builder(HlsRequest from) {
      this.source = from.source;
      this.outputDirectory = from.outputDirectory;
      this.ladder = from.ladder;
      this.codec = from.codec;
      this.hardware = from.hardware;
      this.audio = from.audio;
      this.contents = from.contents;
      this.segmentDuration = from.segmentDuration;
      this.segmentFormat = from.segmentFormat;
      this.strategy = from.strategy;
      this.master = from.master;
      this.tracks = from.tracks;
      this.picks = from.picks;
      this.encryption = from.encryption;
    }

    public Builder source(Path value) {
      this.source = value;
      return this;
    }

    public Builder outputDirectory(Path value) {
      this.outputDirectory = value;
      return this;
    }

    public Builder ladder(Ladder value) {
      this.ladder = value;
      return this;
    }

    public Builder codec(VideoCodec value) {
      this.codec = value;
      return this;
    }

    public Builder hardware(HardwareProfile value) {
      this.hardware = value;
      return this;
    }

    public Builder audio(AudioSettings value) {
      this.audio = value;
      return this;
    }

    public Builder contents(Set<HlsContent> value) {
      this.contents = value;
      return this;
    }

    public Builder segmentDuration(Duration value) {
      this.segmentDuration = value;
      return this;
    }

    public Builder segmentFormat(SegmentFormat value) {
      this.segmentFormat = value;
      return this;
    }

    public Builder strategy(PackagingStrategy value) {
      this.strategy = value;
      return this;
    }

    public Builder master(MasterMode value) {
      this.master = value;
      return this;
    }

    public Builder tracks(TrackOptions value) {
      this.tracks = value;
      return this;
    }

    public Builder picks(TrackPicks value) {
      this.picks = value;
      return this;
    }

    public Builder encryption(Optional<HlsEncryption> value) {
      this.encryption = value;
      return this;
    }

    /** @throws IllegalArgumentException when the values do not make a valid HlsRequest */
    public HlsRequest build() {
      return new HlsRequest(source, outputDirectory, ladder, codec, hardware, audio, contents, segmentDuration, segmentFormat, strategy, master, tracks, picks, encryption);
    }
  }
}
