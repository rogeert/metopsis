package com.metopsis.server.api;

import com.metopsis.core.FFmpegBinary;
import com.metopsis.core.FFprobe;
import com.metopsis.jobs.spec.JobFile;
import com.metopsis.jobs.spec.JobFileCompiler;
import com.metopsis.jobs.spec.JobFileParser;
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

  public JobFiles(FFprobe ffprobe, FFmpegBinary binary, MetopsisServerProperties properties) {
    this.ffprobe = ffprobe;
    this.binary = binary;
    this.properties = properties;
  }

  /** Throws {@code JobFileException} listing every problem found. */
  public JobFileCompiler.Compilation compile(String text, Map<String, String> variables) throws InterruptedException {
    JobFileParser parser = JobFileParser.relativeTo(properties.jobsDirectory()).withEnvironment(name -> null);
    for (Map.Entry<String, String> variable : variables.entrySet()) {
      parser = parser.withVariable(variable.getKey(), variable.getValue());
    }
    JobFile file = parser.parse(text, "request");
    return JobFileCompiler.using(ffprobe).checking(binary.capabilities()).compile(file);
  }
}
