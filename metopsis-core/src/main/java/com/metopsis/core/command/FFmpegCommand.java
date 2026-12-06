package com.metopsis.core.command;

import com.metopsis.core.internal.util.Lists;
import com.metopsis.core.filter.FilterGraph;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.function.UnaryOperator;

/**
 * An immutable FFmpeg invocation: global options, inputs, an optional complex filtergraph and one
 * or more outputs. It renders to an argument list, never to a shell string, so nothing is ever
 * subject to shell quoting.
 *
 * <pre>{@code
 * FFmpegCommand command = FFmpegCommand.create()
 *     .global(g -> g.withOverwrite(true))
 *     .input(Input.of(source))
 *     .output(Output.to(target)
 *         .map(StreamSpecifier.video(0).fromInput(0))
 *         .videoCodec("libx264")
 *         .option("-crf", "22"));
 * }</pre>
 *
 * <p>Progress and statistics options are not part of the command: they are owned by the runner.
 */
public record FFmpegCommand(
    GlobalOptions global, List<Input> inputs, Optional<FilterGraph> filterGraph, List<Output> outputs) {

  public FFmpegCommand {
    Objects.requireNonNull(global, "global");
    Objects.requireNonNull(filterGraph, "filterGraph");
    inputs = List.copyOf(inputs);
    outputs = List.copyOf(outputs);
  }

  public static FFmpegCommand create() {
    return new FFmpegCommand(GlobalOptions.defaults(), List.of(), Optional.empty(), List.of());
  }

  public FFmpegCommand global(GlobalOptions value) {
    return new FFmpegCommand(value, inputs, filterGraph, outputs);
  }

  public FFmpegCommand global(UnaryOperator<GlobalOptions> customizer) {
    return global(customizer.apply(global));
  }

  public FFmpegCommand input(Input input) {
    return new FFmpegCommand(global, Lists.append(inputs, input), filterGraph, outputs);
  }

  public FFmpegCommand filterGraph(FilterGraph graph) {
    return new FFmpegCommand(global, inputs, Optional.of(graph), outputs);
  }

  public FFmpegCommand output(Output output) {
    return new FFmpegCommand(global, inputs, filterGraph, Lists.append(outputs, output));
  }

  /** The arguments that follow the executable. */
  public List<String> toArguments() {
    if (outputs.isEmpty()) {
      throw new IllegalStateException("An FFmpeg command needs at least one output");
    }
    if (inputs.isEmpty() && filterGraph.isEmpty()) {
      throw new IllegalStateException(
          "An FFmpeg command needs at least one input or a filtergraph with source filters");
    }
    List<String> args = new ArrayList<>(global.toArguments());
    inputs.forEach(i -> args.addAll(i.toArguments()));
    filterGraph.ifPresent(
        graph -> {
          args.add("-filter_complex");
          args.add(graph.render());
        });
    outputs.forEach(o -> args.addAll(o.toArguments()));
    return List.copyOf(args);
  }
}
