package com.metopsis.core.media.hardware;

import com.metopsis.core.command.Input;
import com.metopsis.core.command.Output;
import com.metopsis.core.filter.Filter;
import com.metopsis.core.filter.Filters;
import com.metopsis.core.media.EncoderSpeed;
import com.metopsis.core.media.MediaPlanningException;
import com.metopsis.core.media.Requirements;
import com.metopsis.core.media.VideoCodec;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * macOS VideoToolbox: hardware decode into system memory, CPU scaling, hardware encode. Meant for
 * development machines; there is no AV1 encoder.
 */
public record VideoToolbox(EncoderSpeed speed) implements HardwareProfile {

  public VideoToolbox {
    Objects.requireNonNull(speed, "speed");
  }

  @Override
  public String name() {
    return "videotoolbox";
  }

  @Override
  public Input configureInput(Input input) {
    return input.hardwareAcceleration("videotoolbox");
  }

  @Override
  public List<Filter> preprocess(SourceTraits traits) {
    if (traits.hdr()) {
      throw Tonemap.unsupported(name());
    }
    List<Filter> filters = new ArrayList<>();
    if (traits.interlaced()) {
      filters.add(Filter.of("bwdif").arg("mode", "send_frame"));
    }
    return filters;
  }

  @Override
  public List<Filter> scale(int width, int height) {
    return List.of(Filters.scale(width, height), Filters.format("nv12"));
  }

  @Override
  public String encoder(VideoCodec codec) {
    return switch (codec) {
      case H264 -> "h264_videotoolbox";
      case HEVC -> "hevc_videotoolbox";
      case AV1 -> throw new MediaPlanningException("VideoToolbox has no AV1 encoder");
    };
  }

  @Override
  public Output configureEncoder(Output output, VideoCodec codec) {
    Output o = output.videoCodec(encoder(codec)).option("-allow_sw", "0");
    return switch (codec) {
      case H264 -> o.option("-profile:v", "high");
      case HEVC -> o.option("-profile:v", "main").option("-tag:v", "hvc1");
      case AV1 -> throw new MediaPlanningException("VideoToolbox has no AV1 encoder");
    };
  }

  @Override
  public boolean supportsVbv(VideoCodec codec) {
    return false;
  }

  @Override
  public Requirements requirements(VideoCodec codec, SourceTraits traits) {
    Requirements r =
        Requirements.none()
            .withEncoder(encoder(codec))
            .withHardwareAcceleration("videotoolbox")
            .withFilters("scale", "format", "split", "setsar");
    return traits.interlaced() ? r.withFilters("bwdif") : r;
  }
}
