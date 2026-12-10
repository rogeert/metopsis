package com.metopsis.core.media.hardware;

import com.metopsis.core.command.GlobalOptions;
import com.metopsis.core.command.Input;
import com.metopsis.core.command.Output;
import com.metopsis.core.filter.Filter;
import com.metopsis.core.filter.Filters;
import com.metopsis.core.media.EncoderSpeed;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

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
  public Filter deinterlacer() {
    return Filter.of("deinterlace_vaapi");
  }

  @Override
  public List<Filter> scale(int width, int height) {
    return List.of(Filters.scaleVaapi(width, height).arg("format", "nv12"));
  }

  @Override
  public Optional<String> hardwareAcceleration() {
    return Optional.of("vaapi");
  }

  @Override
  public Output encoderOptions(Output output) {
    return output.option("-rc_mode", "VBR");
  }
}
