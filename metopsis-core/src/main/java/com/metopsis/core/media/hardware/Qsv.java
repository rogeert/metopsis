package com.metopsis.core.media.hardware;

import com.metopsis.core.command.Input;
import com.metopsis.core.command.Output;
import com.metopsis.core.filter.Filter;
import com.metopsis.core.filter.Filters;
import com.metopsis.core.media.EncoderSpeed;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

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
  public Filter deinterlacer() {
    return Filter.of("deinterlace_qsv");
  }

  @Override
  public List<Filter> scale(int width, int height) {
    return List.of(Filters.scaleQsv(width, height).arg("format", "nv12"));
  }

  @Override
  public Optional<String> hardwareAcceleration() {
    return Optional.of("qsv");
  }

  @Override
  public Output encoderOptions(Output output) {
    return output.option("-preset", preset()).option("-forced_idr", "1");
  }

  private String preset() {
    return switch (speed) {
      case FAST -> "faster";
      case BALANCED -> "medium";
      case QUALITY -> "slower";
    };
  }
}
