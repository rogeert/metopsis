package com.metopsis.core.media.hardware;

import com.metopsis.core.command.Input;
import com.metopsis.core.command.Output;
import com.metopsis.core.filter.Filter;
import com.metopsis.core.media.EncoderSpeed;
import com.metopsis.core.media.Requirements;
import com.metopsis.core.media.VideoCodec;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/** Intel Quick Sync (oneVPL), zero-copy: QSV decode, {@code scale_qsv}, QSV encode. */
public record Qsv(EncoderSpeed speed) implements HardwareProfile {

  public Qsv {
    Objects.requireNonNull(speed, "speed");
  }

  @Override
  public String name() {
    return "qsv";
  }

  @Override
  public Input configureInput(Input input) {
    return input.hardwareAcceleration("qsv").hardwareOutputFormat("qsv");
  }

  @Override
  public List<Filter> preprocess(SourceTraits traits) {
    if (traits.hdr()) {
      throw Tonemap.unsupported(name());
    }
    List<Filter> filters = new ArrayList<>();
    if (traits.interlaced()) {
      filters.add(Filter.of("deinterlace_qsv"));
    }
    return filters;
  }

  @Override
  public List<Filter> scale(int width, int height) {
    return List.of(Filter.of("scale_qsv").arg("w", width).arg("h", height).arg("format", "nv12"));
  }

  @Override
  public String encoder(VideoCodec codec) {
    return switch (codec) {
      case H264 -> "h264_qsv";
      case HEVC -> "hevc_qsv";
      case AV1 -> "av1_qsv";
    };
  }

  @Override
  public Output configureEncoder(Output output, VideoCodec codec) {
    Output o = output.videoCodec(encoder(codec)).option("-preset", preset()).option("-forced_idr", "1");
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
            .withHardwareAcceleration("qsv")
            .withFilters("scale_qsv", "split", "setsar");
    return traits.interlaced() ? r.withFilters("deinterlace_qsv") : r;
  }

  private String preset() {
    return switch (speed) {
      case FAST -> "faster";
      case BALANCED -> "medium";
      case QUALITY -> "slower";
    };
  }
}
