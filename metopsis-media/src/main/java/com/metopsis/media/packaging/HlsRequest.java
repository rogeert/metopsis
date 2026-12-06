package com.metopsis.media.packaging;

import com.metopsis.media.VideoCodec;
import com.metopsis.media.hardware.HardwareProfile;
import com.metopsis.media.ladder.Ladder;
import java.nio.file.Path;
import java.time.Duration;
import java.util.Objects;

/**
 * What to package. Start from {@link #of(Path, Path)} and adjust:
 *
 * <pre>{@code
 * HlsRequest.of(source, outputDir)
 *     .withHardware(HardwareProfile.nvenc())
 *     .withCodec(VideoCodec.HEVC)
 *     .withAudio(AudioSettings.defaults().withLanguages("ita", "eng"));
 * }</pre>
 *
 * <p>{@code source} and {@code outputDirectory} are made absolute and normalized here, so every
 * path derived from them (playlists, segment patterns, subtitle files) is consistent no matter how
 * the caller spelled them. This reads only the working directory, never the file system, so
 * planning stays pure.
 *
 * @param subtitles whether text subtitle tracks are exported as WebVTT renditions
 * @param segmentDuration target segment length; key frames are forced on these boundaries
 */
public record HlsRequest(
    Path source,
    Path outputDirectory,
    Ladder ladder,
    VideoCodec codec,
    HardwareProfile hardware,
    AudioSettings audio,
    boolean subtitles,
    Duration segmentDuration,
    SegmentFormat segmentFormat,
    PackagingStrategy strategy) {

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
    source = source.toAbsolutePath().normalize();
    outputDirectory = outputDirectory.toAbsolutePath().normalize();
    if (segmentDuration.compareTo(Duration.ofSeconds(1)) < 0) {
      throw new IllegalArgumentException("segmentDuration must be at least 1 s");
    }
    if (segmentFormat == SegmentFormat.MPEG_TS && codec != VideoCodec.H264) {
      throw new IllegalArgumentException(codec + " in HLS requires fMP4 segments");
    }
  }

  /** Standard ladder, H.264, CPU, all audio, subtitles, 6 s fMP4 segments, single pass. */
  public static HlsRequest of(Path source, Path outputDirectory) {
    return new HlsRequest(
        source,
        outputDirectory,
        Ladder.standard(),
        VideoCodec.H264,
        HardwareProfile.cpu(),
        AudioSettings.defaults(),
        true,
        Duration.ofSeconds(6),
        SegmentFormat.FMP4,
        PackagingStrategy.SINGLE_PASS);
  }

  public HlsRequest withLadder(Ladder value) {
    return new HlsRequest(source, outputDirectory, value, codec, hardware, audio, subtitles, segmentDuration, segmentFormat, strategy);
  }

  public HlsRequest withCodec(VideoCodec value) {
    return new HlsRequest(source, outputDirectory, ladder, value, hardware, audio, subtitles, segmentDuration, segmentFormat, strategy);
  }

  public HlsRequest withHardware(HardwareProfile value) {
    return new HlsRequest(source, outputDirectory, ladder, codec, value, audio, subtitles, segmentDuration, segmentFormat, strategy);
  }

  public HlsRequest withAudio(AudioSettings value) {
    return new HlsRequest(source, outputDirectory, ladder, codec, hardware, value, subtitles, segmentDuration, segmentFormat, strategy);
  }

  public HlsRequest withSubtitles(boolean value) {
    return new HlsRequest(source, outputDirectory, ladder, codec, hardware, audio, value, segmentDuration, segmentFormat, strategy);
  }

  public HlsRequest withSegmentDuration(Duration value) {
    return new HlsRequest(source, outputDirectory, ladder, codec, hardware, audio, subtitles, value, segmentFormat, strategy);
  }

  public HlsRequest withSegmentFormat(SegmentFormat value) {
    return new HlsRequest(source, outputDirectory, ladder, codec, hardware, audio, subtitles, segmentDuration, value, strategy);
  }

  public HlsRequest withStrategy(PackagingStrategy value) {
    return new HlsRequest(source, outputDirectory, ladder, codec, hardware, audio, subtitles, segmentDuration, segmentFormat, value);
  }
}
