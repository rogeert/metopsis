package com.metopsis.core.command;

import com.metopsis.core.internal.util.Lists;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * Options placed before the first input.
 *
 * <p>Overwrite behaviour is always explicit ({@code -y} or {@code -n}): without either, FFmpeg asks
 * on stdin whether to overwrite an existing file, which hangs a non-interactive process.
 *
 * @param overwrite {@code true} renders {@code -y}, {@code false} renders {@code -n}
 * @param logLevel stderr verbosity; always rendered with the {@code level} flag so that each line
 *     carries a parseable {@code [level]} prefix
 * @param hideBanner whether to suppress the version banner
 * @param extra any further global options, in order
 */
public record GlobalOptions(
    boolean overwrite, LogLevel logLevel, boolean hideBanner, List<Option> extra) {

  public GlobalOptions {
    Objects.requireNonNull(logLevel, "logLevel");
    extra = List.copyOf(extra);
  }

  /** No overwrite, {@code info} level, banner hidden. */
  public static GlobalOptions defaults() {
    return new GlobalOptions(false, LogLevel.INFO, true, List.of());
  }

  public GlobalOptions withOverwrite(boolean value) {
    return new GlobalOptions(value, logLevel, hideBanner, extra);
  }

  public GlobalOptions withLogLevel(LogLevel value) {
    return new GlobalOptions(overwrite, value, hideBanner, extra);
  }

  public GlobalOptions withHideBanner(boolean value) {
    return new GlobalOptions(overwrite, logLevel, value, extra);
  }

  public GlobalOptions with(Option option) {
    return new GlobalOptions(overwrite, logLevel, hideBanner, Lists.append(extra, option));
  }

  /** {@code -filter_complex_threads n}. */
  public GlobalOptions filterComplexThreads(int threads) {
    return with(Option.of("-filter_complex_threads", Integer.toString(threads)));
  }

  /** {@code -init_hw_device spec}, e.g. {@code cuda=gpu:0} or {@code vaapi=va:/dev/dri/renderD128}. */
  public GlobalOptions initHardwareDevice(String spec) {
    return with(Option.of("-init_hw_device", spec));
  }

  public List<String> toArguments() {
    List<String> args = new ArrayList<>();
    if (hideBanner) {
      args.add("-hide_banner");
    }
    args.add("-loglevel");
    args.add("level+" + logLevel.ffmpegName());
    args.add(overwrite ? "-y" : "-n");
    extra.forEach(o -> args.addAll(o.tokens()));
    return List.copyOf(args);
  }
}
