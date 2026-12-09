package com.metopsis.core.media.hardware;

import com.metopsis.core.command.Input;
import com.metopsis.core.command.Output;
import com.metopsis.core.filter.Filter;
import com.metopsis.core.filter.Filters;
import com.metopsis.core.media.EncoderSpeed;
import com.metopsis.core.media.MediaPlanningException;
import com.metopsis.core.media.VideoCodec;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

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
  public Filter deinterlacer() {
    return Filter.of("bwdif").arg("mode", "send_frame");
  }

  @Override
  public List<Filter> scale(int width, int height) {
    return List.of(Filters.scale(width, height), Filters.format("nv12"));
  }

  @Override
  public Optional<String> hardwareAcceleration() {
    return Optional.of("videotoolbox");
  }

  @Override
  public String encoder(VideoCodec codec) {
    if (codec == VideoCodec.AV1) {
      throw new MediaPlanningException("VideoToolbox has no AV1 encoder");
    }
    return HardwareProfile.super.encoder(codec);
  }

  @Override
  public Output encoderOptions(Output output) {
    return output.option("-allow_sw", "0");
  }

  @Override
  public boolean supportsVbv(VideoCodec codec) {
    return false;
  }
}
