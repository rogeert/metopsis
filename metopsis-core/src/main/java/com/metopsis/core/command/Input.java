package com.metopsis.core.command;

import com.metopsis.core.internal.util.Lists;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * An input file or URL together with the options that apply to it ({@code [options] -i url}).
 *
 * <p>Immutable; every {@code with}-style method returns a new instance.
 */
public record Input(String url, List<Option> options) {

  public Input {
    Objects.requireNonNull(url, "url");
    if (url.isBlank()) {
      throw new IllegalArgumentException("Input url must not be blank");
    }
    options = List.copyOf(options);
  }

  public static Input of(Path path) {
    return new Input(path.toAbsolutePath().toString(), List.of());
  }

  public static Input of(String url) {
    return new Input(url, List.of());
  }

  /** A libavfilter source graph, e.g. {@code testsrc2=size=1280x720:rate=25:duration=5}. */
  public static Input lavfi(String sourceGraph) {
    return of(sourceGraph).format("lavfi");
  }

  public Input with(Option option) {
    return new Input(url, Lists.append(options, option));
  }

  public Input option(String name, String value) {
    return with(Option.of(name, value));
  }

  public Input flag(String name) {
    return with(Option.flag(name));
  }

  /** {@code -f}: force the demuxer. */
  public Input format(String format) {
    return option("-f", format);
  }

  /** {@code -ss}: input seeking (fast, keyframe-based then decoded to the exact point). */
  public Input seek(Duration position) {
    return option("-ss", TimeFormat.seconds(position));
  }

  /** {@code -t}: limit the amount of input read. */
  public Input duration(Duration duration) {
    return option("-t", TimeFormat.seconds(duration));
  }

  /** {@code -re}: read at native frame rate (live simulation). */
  public Input readAtNativeRate() {
    return flag("-re");
  }

  /** {@code -stream_loop n}; {@code -1} loops forever. */
  public Input streamLoop(int count) {
    return option("-stream_loop", Integer.toString(count));
  }

  /** {@code -hwaccel method}, e.g. {@code cuda}, {@code vaapi}, {@code qsv}, {@code videotoolbox}. */
  public Input hardwareAcceleration(String method) {
    return option("-hwaccel", method);
  }

  /**
   * {@code -hwaccel_output_format}: keep decoded frames in GPU memory (zero-copy). Downstream
   * filters must then be hardware filters ({@code scale_cuda}, {@code scale_vaapi}, ...).
   */
  public Input hardwareOutputFormat(String format) {
    return option("-hwaccel_output_format", format);
  }

  /** {@code -hwaccel_device}. */
  public Input hardwareDevice(String device) {
    return option("-hwaccel_device", device);
  }

  /** {@code -c:<type> decoder}: force a decoder for a stream type. */
  public Input decoder(StreamType type, String decoder) {
    return option("-c:" + type.code(), decoder);
  }

  public List<String> toArguments() {
    List<String> args = new ArrayList<>();
    options.forEach(o -> args.addAll(o.tokens()));
    args.add("-i");
    args.add(url);
    return List.copyOf(args);
  }
}
