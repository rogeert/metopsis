package com.metopsis.server.api;

import com.metopsis.core.FFmpegBinary;
import com.metopsis.core.FFprobe;
import com.metopsis.engine.JobEngine;
import com.metopsis.engine.jobfile.JobFile;
import com.metopsis.engine.jobfile.JobFileCompiler;
import com.metopsis.engine.jobfile.JobFileParser;
import com.metopsis.engine.jobfile.JobRefResolver;
import com.metopsis.server.MetopsisServerProperties;
import java.nio.file.Path;
import java.util.Map;
import java.util.Optional;
import org.springframework.stereotype.Component;

/**
 * Parses and compiles job files sent to the API.
 *
 * <p>Unlike the CLI, {@code ${env:NAME}} is not resolved: a remote caller must not be able to read
 * the server's environment (credentials often live there). Variables come from the request
 * instead. Relative paths resolve against {@code metopsis.server.jobs-directory}.
 */
@Component
public final class JobFiles {

  private final FFprobe ffprobe;
  private final FFmpegBinary binary;
  private final MetopsisServerProperties properties;
  private final JobEngine engine;

  public JobFiles(FFprobe ffprobe, FFmpegBinary binary, MetopsisServerProperties properties, JobEngine engine) {
    this.ffprobe = ffprobe;
    this.binary = binary;
    this.properties = properties;
    this.engine = engine;
  }

  /** Throws {@code JobFileException} listing every problem found. */
  public JobFileCompiler.Compilation compile(String text, Map<String, String> variables) throws InterruptedException {
    JobFileParser parser = JobFileParser.relativeTo(properties.jobsPath()).withEnvironment(name -> null);
    for (Map.Entry<String, String> variable : variables.entrySet()) {
      parser = parser.withVariable(variable.getKey(), variable.getValue());
    }
    JobFile file = parser.parse(text, "request");
    // after: entries name jobs of earlier batches: this server's
    JobFileCompiler compiler = JobFileCompiler.using(ffprobe).checking(binary.capabilities()).resolving(JobRefResolver.of(engine));
    // encrypted packages keep their keys here, where nginx serves them from
    Optional<Path> keyStore = properties.playback().keyStorePath();
    if (keyStore.isPresent()) {
      compiler = compiler.keyStore(keyStore.get());
    }
    return compiler.compile(file);
  }
}
