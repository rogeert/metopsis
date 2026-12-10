package com.metopsis.cli;

import com.metopsis.core.MetopsisException;
import com.metopsis.engine.JobGraph;
import com.metopsis.engine.jobfile.JobFile;
import com.metopsis.engine.jobfile.JobFileCompiler;
import com.metopsis.engine.jobfile.JobFileException;
import com.metopsis.engine.jobfile.JobFileParser;
import com.metopsis.engine.jobfile.Problem;
import com.metopsis.core.media.ladder.VideoRendition;
import com.metopsis.core.media.packaging.HlsContent;
import com.metopsis.core.media.packaging.HlsPlan;
import com.metopsis.core.media.packaging.HlsRequest;
import com.metopsis.core.media.packaging.MasterMode;
import java.io.IOException;
import java.io.PrintStream;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.util.Map;
import java.util.Optional;

/** Loading, compiling and describing job files, shared by {@code run} and {@code validate}. */
final class JobFiles {

  /** Either a compilation or the exit code to return. */
  record Loaded(Optional<JobFileCompiler.Compilation> compilation, int exitCode) {}

  private JobFiles() {}

  static Loaded load(Path file, Map<String, String> variables, Optional<Path> keyStore, Environment env, PrintStream err)
      throws InterruptedException {
    try {
      JobFile parsed = JobFileParser.parseFile(file, variables);
      JobFileCompiler compiler = JobFileCompiler.using(env.ffprobe()).checking(env.binary().capabilities());
      if (keyStore.isPresent()) {
        compiler = compiler.keyStore(keyStore.get());
      }
      JobFileCompiler.Compilation compiled = compiler.compile(parsed);
      return new Loaded(Optional.of(compiled), ExitCodes.OK);
    } catch (NoSuchFileException e) {
      err.println("metopsis: no such file: " + file);
      return new Loaded(Optional.empty(), ExitCodes.INVALID);
    } catch (IOException e) {
      err.println("metopsis: cannot read " + file + ": " + e.getMessage());
      return new Loaded(Optional.empty(), ExitCodes.ENVIRONMENT);
    } catch (JobFileException e) {
      err.println(file.getFileName() + ": " + (e.problems().size() == 1 ? "1 problem" : e.problems().size() + " problems"));
      for (Problem p : e.problems()) {
        err.println("  " + p);
      }
      return new Loaded(Optional.empty(), ExitCodes.INVALID);
    } catch (MetopsisException e) {
      err.println("metopsis: " + e.getMessage());
      return new Loaded(Optional.empty(), ExitCodes.ENVIRONMENT);
    }
  }

  /** What would run: plans, then the job graph in execution order. */
  static void describe(JobFileCompiler.Compilation compilation, PrintStream out) {
    Glyphs glyphs = Glyphs.forStream(out);
    for (Map.Entry<String, HlsPlan> entry : compilation.plans().entrySet()) {
      HlsPlan plan = entry.getValue();
      HlsRequest request = plan.request();
      String strategy = request.strategy().name().toLowerCase(java.util.Locale.ROOT).replace('_', '-');
      boolean merge = request.master() == MasterMode.MERGE;
      String type = !merge ? "hls" : request.includes(HlsContent.AUDIO) ? "hls-audio" : "hls-subtitles";
      out.println(type + " " + entry.getKey() + ": " + request.source().getFileName() + " " + glyphs.arrow() + " " + request.outputDirectory()
          + (merge ? " (adds to the package's master)" : "")
          + "  (" + (request.includes(HlsContent.VIDEO) ? request.hardware().name() + ", " + request.codec() + ", " : "") + strategy + ")");
      for (VideoRendition v : plan.video()) {
        out.printf("    %-9s %5dx%-5d %6d kbps  peak %6d  %s%n", v.name(), v.width(), v.height(), v.bitrateKbps(), v.maxRateKbps(), v.level().codecs());
      }
      plan.audio().forEach(a -> out.println("    " + a.name() + "     " + a.displayName() + (a.isDefault() ? " (default)" : "")));
      plan.subtitles().forEach(s -> out.println("    " + s.name() + "     " + s.displayName() + (s.isDefault() ? " (default)" : "")));
      plan.warnings().forEach(w -> out.println("    ! " + w));
    }
    JobGraph graph = compilation.graph();
    out.println(graph.nodes().size() + " job(s)" + graph.group().map(g -> " in group " + g).orElse("") + ", pools " + compilation.pools() + ":");
    for (JobGraph.Node node : graph.nodes()) {
      out.println("  " + node.key() + "  [" + node.spec().pool() + "]"
          + (node.dependsOn().isEmpty() ? "" : "  after " + String.join(", ", node.dependsOn())));
    }
  }
}
