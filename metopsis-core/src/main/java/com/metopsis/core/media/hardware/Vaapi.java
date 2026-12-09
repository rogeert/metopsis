package com.metopsis.core.media.hardware;

import com.metopsis.core.command.GlobalOptions;
import com.metopsis.core.command.Input;
import com.metopsis.core.command.Output;
import com.metopsis.core.filter.Filter;
import com.metopsis.core.media.EncoderSpeed;
import com.metopsis.core.media.Requirements;
import com.metopsis.core.media.VideoCodec;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * VA-API (Intel/AMD on Linux), zero-copy: decode, {@code scale_vaapi}, encode all on the render
 * node. In containers the render node must be passed through ({@code /dev/dri}).
 *
 * @param device DRM render node, e.g. {@code /dev/dri/renderD128}
 */
public record Vaapi(String device, EncoderSpeed speed) implements HardwareProfile {

  public static final String DEFAULT_DEVICE = "/dev/dri/renderD128";
  private static final String DEVICE_NAME = "va";

  public Vaapi {
    Objects.requireNonNull(device, "device");
    Objects.requireNonNull(speed, "speed");
  }

  public Vaapi withDevice(String value) {
    return new Vaapi(value, speed);
  }

  @Override
  public String name() {
    return "vaapi";
  }

  @Override
  public GlobalOptions configureGlobal(GlobalOptions global) {
    return global.initHardwareDevice("vaapi=" + DEVICE_NAME + ":" + device);
  }

  @Override
  public Input configureInput(Input input) {
    return input
        .hardwareAcceleration("vaapi")
        .hardwareDevice(DEVICE_NAME)
        .hardwareOutputFormat("vaapi");
  }

  @Override
  public List<Filter> preprocess(SourceTraits traits) {
    if (traits.hdr()) {
      throw Tonemap.unsupported(name());
    }
    List<Filter> filters = new ArrayList<>();
    if (traits.interlaced()) {
      filters.add(Filter.of("deinterlace_vaapi"));
    }
    return filters;
  }

  @Override
  public List<Filter> scale(int width, int height) {
    return List.of(Filter.of("scale_vaapi").arg("w", width).arg("h", height).arg("format", "nv12"));
  }

  @Override
  public String encoder(VideoCodec codec) {
    return switch (codec) {
      case H264 -> "h264_vaapi";
      case HEVC -> "hevc_vaapi";
      case AV1 -> "av1_vaapi";
    };
  }

  @Override
  public Output configureEncoder(Output output, VideoCodec codec) {
    Output o = output.videoCodec(encoder(codec)).option("-rc_mode", "VBR");
    return switch (codec) {
      case H264 -> o.option("-profile:v", "high");
      case HEVC -> o.option("-profile:v", "main").option("-tag:v", "hvc1");
      case AV1 -> o;
    };
  }

  @Override
  public Requirements requirements(VideoCodec codec, SourceTraits traits) {
    Requirements r =
        Requirements.none()
            .withEncoder(encoder(codec))
            .withHardwareAcceleration("vaapi")
            .withFilters("scale_vaapi", "split", "setsar");
    return traits.interlaced() ? r.withFilters("deinterlace_vaapi") : r;
  }
}
