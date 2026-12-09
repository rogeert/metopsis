package com.metopsis.server.api;

import com.metopsis.core.FFmpegBinary;
import com.metopsis.core.FFprobe;
import com.metopsis.jobs.JobEngine;
import com.metopsis.jobs.spec.JobFile;
import com.metopsis.jobs.spec.JobFileCompiler;
import com.metopsis.jobs.spec.JobFileParser;
import com.metopsis.jobs.spec.JobRefResolver;
import com.metopsis.server.MetopsisServerProperties;
import java.util.Map;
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
    return JobFileCompiler.using(ffprobe).checking(binary.capabilities()).resolving(JobRefResolver.of(engine)).compile(file);
  }
}
