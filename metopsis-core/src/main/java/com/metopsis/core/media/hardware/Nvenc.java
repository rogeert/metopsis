package com.metopsis.core.media.hardware;

import com.metopsis.core.command.Input;
import com.metopsis.core.command.Output;
import com.metopsis.core.filter.Filter;
import com.metopsis.core.filter.Filters;
import com.metopsis.core.media.EncoderSpeed;
import com.metopsis.core.media.VideoCodec;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/**
 * NVIDIA: NVDEC decoding, CUDA filters, NVENC encoding.
 *
 * <p>With {@code zeroCopy} (default) frames stay in GPU memory from decoder to encoder ({@code
 * -hwaccel_output_format cuda}, {@code scale_cuda}): no PCIe round trips, very low CPU. Without it,
 * NVDEC decodes into system memory, scaling runs on the CPU and NVENC uploads frames itself; slower,
 * but survives sources NVDEC cannot decode.
 *
 * <p>Consumer GPUs limit concurrent NVENC sessions; each rendition is one session. Size the
 * {@code nvenc} engine pool accordingly.
 *
 * @param device CUDA device index
 */
public record Nvenc(int device, EncoderSpeed speed, boolean zeroCopy) implements HardwareProfile {

  public Nvenc {
    if (device < 0) {
      throw new IllegalArgumentException("device must be >= 0");
    }
    Objects.requireNonNull(speed, "speed");
  }

  public Nvenc withDevice(int value) {
    return new Nvenc(value, speed, zeroCopy);
  }

  public Nvenc withSpeed(EncoderSpeed value) {
    return new Nvenc(device, value, zeroCopy);
  }

  public Nvenc withZeroCopy(boolean value) {
    return new Nvenc(device, speed, value);
  }

  @Override
  public String name() {
    return "nvenc";
  }

  @Override
  public Input configureInput(Input input) {
    Input in = input.hardwareAcceleration("cuda").hardwareDevice(Integer.toString(device));
    return zeroCopy ? in.hardwareOutputFormat("cuda") : in;
  }

  @Override
  public Filter deinterlacer() {
    return Filter.of(zeroCopy ? "bwdif_cuda" : "bwdif").arg("mode", "send_frame");
  }

  @Override
  public List<Filter> scale(int width, int height) {
    if (zeroCopy) {
      return List.of(Filters.scaleCuda(width, height).arg("format", "nv12"));
    }
    return List.of(Filters.scale(width, height), Filters.format("yuv420p"));
  }

  @Override
  public Optional<String> hardwareAcceleration() {
    return Optional.of("cuda");
  }

  @Override
  public Output encoderOptions(Output output) {
    return output
        .option("-gpu", Integer.toString(device))
        .option("-preset", preset())
        .option("-tune", "hq")
        .option("-rc", "vbr")
        .option("-spatial-aq", "1")
        .option("-forced-idr", "1");
  }

  @Override
  public Optional<String> levelOption(VideoCodec codec) {
    return codec == VideoCodec.H264 ? Optional.of("-level") : Optional.empty();
  }

  private String preset() {
    return switch (speed) {
      case FAST -> "p3";
      case BALANCED -> "p5";
      case QUALITY -> "p7";
    };
  }
}
