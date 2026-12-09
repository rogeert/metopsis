package com.metopsis.core.media.hardware;

import com.metopsis.core.command.Output;
import com.metopsis.core.filter.Filter;
import com.metopsis.core.filter.Filters;
import com.metopsis.core.media.EncoderSpeed;
import com.metopsis.core.media.Requirements;
import com.metopsis.core.media.VideoCodec;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/**
 * Software pipeline: libx264, libx265, libsvtav1. The only profile that tone-maps HDR to SDR (via
 * zimg), because the result is deterministic across machines.
 */
public record Cpu(EncoderSpeed speed) implements HardwareProfile {

  public Cpu {
    Objects.requireNonNull(speed, "speed");
  }

  public Cpu withSpeed(EncoderSpeed value) {
    return new Cpu(value);
  }

  @Override
  public String name() {
    return "cpu";
  }

  @Override
  public List<Filter> preprocess(SourceTraits traits) {
    List<Filter> filters = new ArrayList<>();
    if (traits.interlaced()) {
      filters.add(Filter.of("bwdif").arg("mode", "send_frame"));
    }
    if (traits.hdr()) {
      filters.addAll(Tonemap.zimgToSdr());
    }
    return filters;
  }

  @Override
  public List<Filter> scale(int width, int height) {
    return List.of(Filters.scale(width, height), Filters.format("yuv420p"));
  }

  @Override
  public String encoder(VideoCodec codec) {
    return switch (codec) {
      case H264 -> "libx264";
      case HEVC -> "libx265";
      case AV1 -> "libsvtav1";
    };
  }

  @Override
  public Output configureEncoder(Output output, VideoCodec codec) {
    Output o = output.videoCodec(encoder(codec));
    return switch (codec) {
      case H264 ->
          o.option("-preset", x26xPreset())
              .option("-profile:v", "high")
              .option("-forced-idr", "1");
      case HEVC ->
          o.option("-preset", x26xPreset())
              .option("-profile:v", "main")
              .option("-forced-idr", "1")
              .option("-x265-params", "open-gop=0:log-level=warning")
              .option("-tag:v", "hvc1");
      case AV1 -> o.option("-preset", svtPreset());
    };
  }

  /** libsvtav1 only applies a max bitrate in capped-CRF mode, not with a target bitrate. */
  @Override
  public boolean supportsVbv(VideoCodec codec) {
    return codec != VideoCodec.AV1;
  }

  @Override
  public Optional<String> levelOption(VideoCodec codec) {
    return codec == VideoCodec.H264 ? Optional.of("-level") : Optional.empty();
  }

  @Override
  public Requirements requirements(VideoCodec codec, SourceTraits traits) {
    Requirements r = Requirements.none().withEncoder(encoder(codec)).withFilters("scale", "format", "split", "setsar");
    if (traits.interlaced()) {
      r = r.withFilters("bwdif");
    }
    if (traits.hdr()) {
      r = r.withFilters("zscale", "tonemap");
    }
    return r;
  }

  private String x26xPreset() {
    return switch (speed) {
      case FAST -> "veryfast";
      case BALANCED -> "medium";
      case QUALITY -> "slow";
    };
  }

  private String svtPreset() {
    return switch (speed) {
      case FAST -> "10";
      case BALANCED -> "8";
      case QUALITY -> "5";
    };
  }
}
