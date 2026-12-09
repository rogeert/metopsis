package com.metopsis.engine.jobfile;

import com.metopsis.engine.jobfile.JobFile.Defaults;
import com.metopsis.engine.jobfile.JobFile.JobDefinition;
import com.metopsis.engine.jobfile.internal.Interpolator;
import com.metopsis.engine.jobfile.internal.Paths;
import com.metopsis.engine.jobfile.internal.Problems;
import com.metopsis.engine.jobfile.internal.Suggest;
import com.metopsis.engine.jobfile.internal.YamlNode;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.function.Function;
import org.snakeyaml.engine.v2.api.Load;
import org.snakeyaml.engine.v2.api.LoadSettings;
import org.snakeyaml.engine.v2.exceptions.YamlEngineException;
import org.snakeyaml.engine.v2.schema.CoreSchema;

/**
 * Parses {@code metopsis/v1} job files: the document and its variables here, {@code defaults:} and
 * {@code jobs:} in {@link JobReader}, each task type in its own {@link TaskReader}.
 *
 * <ul>
 *   <li>YAML 1.2 core schema: {@code no} is a string, not {@code false}; only maps, lists and
 *       scalars are ever constructed.
 *   <li>Strict: unknown keys are errors, with a "did you mean" hint.
 *   <li>Every problem is reported at once, each with its path ({@code jobs[1].task.codec}).
 *   <li>{@code ${var}} from {@code vars:} or {@link #withVariable overrides}, {@code ${env:NAME}}
 *       from the environment.
 *   <li>Relative paths resolve against the job file's directory.
 * </ul>
 */
public final class JobFileParser {

  private final Path baseDirectory;
  private final Map<String, String> overrides;
  private final Function<String, String> environment;

  private JobFileParser(Path baseDirectory, Map<String, String> overrides, Function<String, String> environment) {
    this.baseDirectory = baseDirectory;
    this.overrides = Map.copyOf(overrides);
    this.environment = environment;
  }

  /** Relative paths resolve against {@code baseDirectory}. */
  public static JobFileParser relativeTo(Path baseDirectory) {
    return new JobFileParser(baseDirectory.toAbsolutePath(), Map.of(), System::getenv);
  }

  /** Overrides (or adds) a variable, like {@code --set name=value}. */
  public JobFileParser withVariable(String name, String value) {
    Map<String, String> copy = new HashMap<>(overrides);
    copy.put(name, value);
    return new JobFileParser(baseDirectory, copy, environment);
  }

  /** Replaces the environment lookup (tests). */
  public JobFileParser withEnvironment(Function<String, String> value) {
    return new JobFileParser(baseDirectory, overrides, value);
  }

  /** Parses a file; relative paths inside resolve against the file's directory. */
  public static JobFile parseFile(Path file, Map<String, String> variables) throws IOException {
    JobFileParser parser = relativeTo(Objects.requireNonNullElse(file.toAbsolutePath().getParent(), Path.of(".")));
    for (Map.Entry<String, String> v : variables.entrySet()) {
      parser = parser.withVariable(v.getKey(), v.getValue());
    }
    return parser.parse(Files.readString(file, StandardCharsets.UTF_8), file.getFileName().toString());
  }

  /** @throws JobFileException listing every problem */
  public JobFile parse(String text, String label) {
    Problems problems = new Problems();
    Object tree;
    try {
      LoadSettings settings =
          LoadSettings.builder()
              .setLabel(label)
              .setSchema(new CoreSchema())
              .setAllowDuplicateKeys(false)
              .setMaxAliasesForCollections(50)
              .build();
      tree = new Load(settings).loadFromString(text);
    } catch (YamlEngineException e) {
      String hint =
          text.contains("${") && String.valueOf(e.getMessage()).contains("flow")
              ? "\nHint: inside { } or [ ] (flow style) quote values that contain ${...}, e.g. input: \"${in}/movie.mkv\""
              : "";
      throw JobFileException.of("", "invalid YAML: " + e.getMessage() + hint);
    }
    YamlNode root = YamlNode.of(tree, "", problems).orElseThrow(() -> new JobFileException(List.of(new Problem("", "the document must be a mapping"))));

    // variables first: they may use the environment, nothing else
    Interpolator envOnly = new Interpolator(Map.of(), environment, problems);
    Map<String, String> variables = new HashMap<>();
    root.stringMap("vars").forEach((k, v) -> variables.put(k, envOnly.resolveString(v, Paths.child("vars", k))));
    variables.putAll(overrides);
    Map<String, Object> resolved = new LinkedHashMap<>();
    Interpolator interpolator = new Interpolator(variables, environment, problems);
    for (String key : List.of("apiVersion", "kind", "group", "defaults", "jobs")) {
      root.raw(key).ifPresent(v -> resolved.put(key, interpolator.resolve(v, key)));
    }
    root.allowOnly("apiVersion", "kind", "group", "vars", "defaults", "jobs");
    YamlNode doc = YamlNode.of(resolved, "", problems).orElseThrow();

    doc.requiredString("apiVersion").filter(v -> !v.equals(JobFile.API_VERSION))
        .ifPresent(v -> problems.add("apiVersion", "unsupported '" + v + "'; expected " + JobFile.API_VERSION));
    doc.requiredString("kind").filter(v -> !v.equals(JobFile.KIND))
        .ifPresent(v -> problems.add("kind", "unsupported '" + v + "'; expected " + JobFile.KIND));
    Optional<String> group = doc.string("group");
    JobReader reader = new JobReader(new TaskReader.FilePaths(baseDirectory));
    Defaults defaults = reader.defaults(doc.object("defaults"));

    List<Object> rawJobs = doc.list("jobs");
    if (rawJobs.isEmpty()) {
      problems.add("jobs", "at least one job is required");
    }
    List<JobDefinition> jobs = new ArrayList<>();
    Set<String> ids = new HashSet<>();
    for (int i = 0; i < rawJobs.size(); i++) {
      String path = Paths.index("jobs", i);
      YamlNode.of(rawJobs.get(i), path, problems).flatMap(o -> reader.job(o, defaults, ids)).ifPresent(jobs::add);
    }
    for (int i = 0; i < jobs.size(); i++) {
      JobDefinition job = jobs.get(i);
      for (String dep : job.dependsOn()) {
        if (dep.equals(job.id())) {
          problems.add("jobs[" + job.id() + "].dependsOn", "a job cannot depend on itself");
        } else if (!ids.contains(dep)) {
          String hint = Suggest.closest(dep, ids).map(s -> "; did you mean '" + s + "'?").orElse("");
          problems.add("jobs[" + job.id() + "].dependsOn", "unknown job '" + dep + "'" + hint);
        }
      }
    }
    problems.throwIfAny();
    return new JobFile(group, defaults, jobs);
  }
}
