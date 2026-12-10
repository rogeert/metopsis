package com.metopsis.engine.jobfile;

import com.metopsis.engine.JobSpec;
import com.metopsis.engine.RetryPolicy;
import com.metopsis.engine.jobfile.JobFile.After;
import com.metopsis.engine.jobfile.JobFile.Defaults;
import com.metopsis.engine.jobfile.JobFile.JobDefinition;
import com.metopsis.engine.jobfile.JobFile.TaskDefinition;
import com.metopsis.engine.jobfile.internal.Paths;
import com.metopsis.engine.jobfile.internal.Problems;
import com.metopsis.engine.jobfile.internal.YamlNode;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Pattern;

/** Reads {@code defaults:} and the entries of {@code jobs:}, which inherit from them. */
final class JobReader {

  private static final Pattern ID = Pattern.compile("[A-Za-z0-9][A-Za-z0-9_.-]*");

  private final TaskReader.FilePaths paths;

  JobReader(TaskReader.FilePaths paths) {
    this.paths = paths;
  }

  Defaults defaults(Optional<YamlNode> section) {
    if (section.isEmpty()) {
      return new Defaults(JobSpec.DEFAULT_PRIORITY, Optional.empty(), RetryPolicy.none(), Optional.empty(), Map.of(), Optional.empty(), List.of());
    }
    YamlNode d = section.get().allowOnly("priority", "pool", "retry", "timeout", "labels", "startAt", "after");
    return new Defaults(
        d.integer("priority", 0, 1000).orElse(JobSpec.DEFAULT_PRIORITY),
        d.string("pool"),
        retry(d, "retry").orElse(RetryPolicy.none()),
        d.duration("timeout"),
        d.stringMap("labels"),
        startAt(d),
        after(d));
  }

  /**
   * @param ids the ids read so far; this job's is added
   * @return empty when a problem was reported
   */
  Optional<JobDefinition> job(YamlNode j, Defaults defaults, Set<String> ids) {
    Problems problems = j.problems();
    j.allowOnly("id", "name", "dependsOn", "priority", "pool", "retry", "timeout", "labels", "startAt", "after", "task");
    Optional<String> id = j.requiredString("id");
    id.ifPresent(v -> {
      if (!ID.matcher(v).matches()) {
        problems.add(j.path("id"), "'" + v + "' must start with a letter or digit and contain only letters, digits, '_', '.', '-'");
      } else if (!ids.add(v)) {
        problems.add(j.path("id"), "duplicate id '" + v + "'");
      }
    });
    Map<String, String> labels = new HashMap<>(defaults.labels());
    labels.putAll(j.stringMap("labels"));
    Optional<TaskDefinition> task = j.object("task").flatMap(t -> TaskReaders.read(t, paths));
    if (!j.has("task")) {
      problems.add(j.path("task"), "is required");
    }
    Optional<Instant> startAt = startAt(j).or(defaults::startAt);
    List<String> dependsOn = j.stringList("dependsOn");
    // the batch's after: its jobs that wait for nothing in the file wait for those, so all of it does
    List<After> after = new ArrayList<>(after(j));
    if (dependsOn.isEmpty()) {
      defaults.after().stream().filter(a -> !after.contains(a)).forEach(after::add);
    }
    if (id.isEmpty() || task.isEmpty()) {
      return Optional.empty();
    }
    return Optional.of(
        new JobDefinition(
            id.get(),
            j.string("name").orElse(id.get()),
            dependsOn,
            j.integer("priority", 0, 1000).orElse(defaults.priority()),
            j.string("pool").or(defaults::pool),
            retry(j, "retry").orElse(defaults.retry()),
            j.duration("timeout").or(defaults::timeout),
            labels,
            task.get(),
            startAt,
            after));
  }

  /**
   * {@code startAt}: an ISO date and time, with an offset ({@code 2026-12-08T02:00:00+01:00}, what
   * the UI writes) or without one, in the server's time zone ({@code 2026-12-08T02:00}).
   */
  private static Optional<Instant> startAt(YamlNode o) {
    return o.string("startAt").flatMap(text -> {
      String t = text.strip();
      try {
        return Optional.of(OffsetDateTime.parse(t).toInstant());
      } catch (DateTimeParseException e) {
        try {
          return Optional.of(LocalDateTime.parse(t).atZone(ZoneId.systemDefault()).toInstant());
        } catch (DateTimeParseException e2) {
          o.problems().add(o.path("startAt"), "expected a date and time such as 2026-12-08T02:00 or 2026-12-08T02:00:00+01:00, found '" + t + "'");
          return Optional.empty();
        }
      }
    });
  }

  /** {@code after}: jobs of earlier batches, as {@code { group, job }} or a job id. */
  private static List<After> after(YamlNode o) {
    List<After> out = new ArrayList<>();
    if (!o.has("after")) {
      return out;
    }
    if (!(o.raw("after").orElse(null) instanceof List<?> items)) {
      o.problems().add(o.path("after"), "expected a list: - { group: <batch>, job: <id in its file> }, or - <job id>");
      return out;
    }
    String at = o.path("after");
    for (int i = 0; i < items.size(); i++) {
      Object item = items.get(i);
      String here = Paths.index(at, i);
      if (item instanceof String id) {
        out.add(new After.ById(id.strip()));
      } else if (item instanceof Map<?, ?>) {
        YamlNode ref = YamlNode.of(item, here, o.problems()).orElseThrow().allowOnly("group", "job");
        Optional<String> group = ref.requiredString("group");
        Optional<String> job = ref.requiredString("job");
        if (group.isPresent() && job.isPresent()) {
          out.add(new After.ByKey(group.get(), job.get()));
        }
      } else {
        o.problems().add(here, "expected { group: <batch>, job: <id in its file> } or a job id");
      }
    }
    return out;
  }

  /** {@code retry}: a number of attempts, or {@code { attempts, backoff, maxBackoff, multiplier }}. */
  private static Optional<RetryPolicy> retry(YamlNode parent, String key) {
    Optional<Object> raw = parent.raw(key);
    if (raw.isEmpty()) {
      return Optional.empty();
    }
    if (raw.get() instanceof Number) {
      return parent.integer(key, 1, 100).map(RetryPolicy::attempts);
    }
    return parent.object(key).map(o -> {
      o.allowOnly("attempts", "backoff", "maxBackoff", "multiplier");
      RetryPolicy base = RetryPolicy.attempts(o.integer("attempts", 1, 100).orElse(1));
      Duration backoff = o.duration("backoff").orElse(base.initialBackoff());
      Duration max = o.duration("maxBackoff").orElse(base.maxBackoff().compareTo(backoff) < 0 ? backoff : base.maxBackoff());
      double multiplier = o.raw("multiplier").filter(Number.class::isInstance).map(n -> ((Number) n).doubleValue()).orElse(base.multiplier());
      if (multiplier < 1) {
        o.problems().add(o.path("multiplier"), "must be >= 1");
        multiplier = 1;
      }
      return new RetryPolicy(base.maxAttempts(), backoff, multiplier, max);
    });
  }
}
