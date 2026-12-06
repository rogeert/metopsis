package com.metopsis.core.command;

import com.metopsis.core.internal.util.Lists;
import com.metopsis.core.filter.FilterChain;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * An output file or URL with its stream mappings and options ({@code [-map ...] [options] url}).
 *
 * <p>Mappings are rendered first and in declaration order, which fixes the order of streams in the
 * output container. Immutable; every builder-style method returns a new instance.
 */
public record Output(String url, List<MapTarget> maps, List<Option> options) {

  public Output {
    Objects.requireNonNull(url, "url");
    if (url.isBlank()) {
      throw new IllegalArgumentException("Output url must not be blank");
    }
    maps = List.copyOf(maps);
    options = List.copyOf(options);
  }

  public static Output to(Path path) {
    return new Output(path.toAbsolutePath().toString(), List.of(), List.of());
  }

  public static Output to(String url) {
    return new Output(url, List.of(), List.of());
  }

  /** Discards the output ({@code -f null -}); useful for analysis passes and benchmarks. */
  public static Output discard() {
    return to("-").format("null");
  }

  // ---- mapping ---------------------------------------------------------------------------------

  public Output map(MapTarget target) {
    return new Output(url, Lists.append(maps, target), options);
  }

  public Output map(StreamSpecifier specifier) {
    return map(MapTarget.stream(specifier));
  }

  /** Maps a labelled filtergraph output, e.g. {@code [v720]}. */
  public Output mapLabel(String label) {
    return map(MapTarget.label(label));
  }

  // ---- generic options -------------------------------------------------------------------------

  public Output with(Option option) {
    return new Output(url, maps, Lists.append(options, option));
  }

  public Output option(String name, String value) {
    return with(Option.of(name, value));
  }

  public Output option(String name, StreamSpecifier stream, String value) {
    return with(Option.of(name, stream, value));
  }

  public Output flag(String name) {
    return with(Option.flag(name));
  }

  // ---- codecs ----------------------------------------------------------------------------------

  public Output codec(StreamSpecifier stream, String codec) {
    return option("-c", stream, codec);
  }

  public Output videoCodec(String codec) {
    return codec(StreamSpecifier.video(), codec);
  }

  public Output audioCodec(String codec) {
    return codec(StreamSpecifier.audio(), codec);
  }

  public Output subtitleCodec(String codec) {
    return codec(StreamSpecifier.subtitle(), codec);
  }

  /** {@code -c copy}: stream-copy everything that is mapped. */
  public Output copyAll() {
    return option("-c", "copy");
  }

  public Output disableVideo() {
    return flag("-vn");
  }

  public Output disableAudio() {
    return flag("-an");
  }

  public Output disableSubtitles() {
    return flag("-sn");
  }

  // ---- video -----------------------------------------------------------------------------------

  /** {@code -pix_fmt}. Leave unset for GPU-resident frames; the hardware scaler decides. */
  public Output pixelFormat(String pixelFormat) {
    return option("-pix_fmt", pixelFormat);
  }

  public Output bitrate(StreamSpecifier stream, String bitrate) {
    return option("-b", stream, bitrate);
  }

  public Output videoBitrate(String bitrate) {
    return bitrate(StreamSpecifier.video(), bitrate);
  }

  public Output audioBitrate(String bitrate) {
    return bitrate(StreamSpecifier.audio(), bitrate);
  }

  /** VBV: {@code -maxrate}. */
  public Output maxRate(StreamSpecifier stream, String rate) {
    return option("-maxrate", stream, rate);
  }

  /** VBV: {@code -bufsize}. */
  public Output bufferSize(StreamSpecifier stream, String size) {
    return option("-bufsize", stream, size);
  }

  /** {@code -r}: output frame rate. */
  public Output frameRate(String rate) {
    return option("-r", rate);
  }

  /** {@code -filter:v}: a simple (single input, single output) video filtergraph. */
  public Output videoFilter(FilterChain chain) {
    return option("-filter:v", chain.render());
  }

  /** {@code -filter:a}: a simple audio filtergraph. */
  public Output audioFilter(FilterChain chain) {
    return option("-filter:a", chain.render());
  }

  // ---- audio -----------------------------------------------------------------------------------

  public Output audioChannels(int channels) {
    return option("-ac", Integer.toString(channels));
  }

  public Output audioSampleRate(int hertz) {
    return option("-ar", Integer.toString(hertz));
  }

  // ---- container -------------------------------------------------------------------------------

  /** {@code -f}: force the muxer. */
  public Output format(String format) {
    return option("-f", format);
  }

  /** {@code -t}: stop writing after {@code duration}. */
  public Output duration(Duration duration) {
    return option("-t", TimeFormat.seconds(duration));
  }

  public Output metadata(String key, String value) {
    return option("-metadata", key + "=" + value);
  }

  public List<String> toArguments() {
    List<String> args = new ArrayList<>();
    for (MapTarget map : maps) {
      args.add("-map");
      args.add(map.toArgument());
    }
    options.forEach(o -> args.addAll(o.tokens()));
    args.add(url);
    return List.copyOf(args);
  }
}
