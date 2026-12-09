package com.metopsis.cli;

import com.metopsis.engine.Job;
import com.metopsis.engine.JobEvent;
import com.metopsis.engine.JobStatus;
import com.metopsis.engine.jobfile.JobFileCompiler;
import java.io.PrintStream;
import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Renders job events.
 *
 * <ul>
 *   <li>{@link Mode#LINES}: one line per state change, progress every few seconds per job (CI logs,
 *       pipes);
 *   <li>{@link Mode#LIVE}: state changes scroll, running jobs are redrawn in place with progress
 *       bars (terminals);
 *   <li>{@link Mode#QUIET}: failures and the summary only.
 * </ul>
 */
final class ProgressView {

  enum Mode {
    LINES,
    LIVE,
    QUIET
  }

  private static final long LINE_PROGRESS_INTERVAL_NANOS = Duration.ofSeconds(5).toNanos();
  private static final int BAR_WIDTH = 24;

  private final PrintStream out;
  private final Mode mode;
  private final Glyphs glyphs;
  private final Map<String, Job> jobs = new LinkedHashMap<>();
  private final Map<String, Long> lastLine = new ConcurrentHashMap<>();
  private int liveLines;
  private Thread ticker;

  ProgressView(PrintStream out, Mode mode) {
    this.out = out;
    this.mode = mode;
    this.glyphs = Glyphs.forStream(out);
  }

  Glyphs glyphs() {
    return glyphs;
  }

  synchronized void start(List<Job> submitted) {
    submitted.forEach(j -> jobs.put(key(j), j));
    if (mode == Mode.LIVE) {
      ticker = Thread.ofVirtual().name("metopsis-cli-render").start(() -> {
        while (!Thread.currentThread().isInterrupted()) {
          redraw();
          try {
            Thread.sleep(250);
          } catch (InterruptedException e) {
            return;
          }
        }
      });
    }
  }

  synchronized void stop() {
    if (ticker != null) {
      ticker.interrupt();
      ticker = null;
      clearLive();
    }
  }

  synchronized void note(String message) {
    clearLive();
    out.println(message);
  }

  synchronized void onEvent(JobEvent event) {
    Job job = event.job();
    String key = key(job);
    jobs.put(key, job);
    String line =
        switch (event) {
          case JobEvent.Started e -> mode == Mode.QUIET ? null : glyphs.started() + " " + key + attempt(job);
          case JobEvent.Succeeded e -> mode == Mode.QUIET ? null : glyphs.succeeded() + " " + key + "  " + elapsed(job);
          case JobEvent.Retrying e -> glyphs.retrying() + " " + key + "  attempt " + job.attempt() + " failed, retrying: " + job.error().orElse("");
          case JobEvent.Failed e -> glyphs.failed() + " " + key + "  " + job.error().orElse("failed");
          case JobEvent.Cancelled e -> glyphs.cancelled() + " " + key + "  cancelled";
          case JobEvent.Skipped e -> mode == Mode.QUIET ? null : glyphs.skipped() + " " + key + "  skipped: " + job.error().orElse("");
          case JobEvent.Progressed e -> mode == Mode.LINES ? throttledProgress(key, job) : null;
          case JobEvent.Submitted e -> null;
          case JobEvent.Queued e -> null;
        };
    if (line != null) {
      clearLive();
      out.println(line);
    }
  }

  synchronized void summary(List<Job> finished) {
    clearLive();
    Map<JobStatus, Integer> counts = new LinkedHashMap<>();
    finished.forEach(j -> counts.merge(j.status(), 1, Integer::sum));
    out.println();
    for (Job j : finished) {
      out.printf("  %-10s %-34s %8s  %s%n", j.status().name().toLowerCase(Locale.ROOT), key(j), elapsed(j),
          j.status() == JobStatus.SUCCEEDED ? "" : j.error().orElse(""));
    }
    List<String> parts = new ArrayList<>();
    counts.forEach((status, n) -> parts.add(n + " " + status.name().toLowerCase(Locale.ROOT)));
    out.println(finished.size() + " job(s): " + String.join(", ", parts));
  }

  // ---- live rendering ----------------------------------------------------------------------------

  private synchronized void redraw() {
    clearLive();
    List<String> lines = new ArrayList<>();
    int done = 0;
    int running = 0;
    int waiting = 0;
    for (Job j : jobs.values()) {
      switch (j.status()) {
        case RUNNING -> {
          running++;
          lines.add(String.format(Locale.ROOT, "  %-30s %s %s", truncate(key(j), 30, glyphs.ellipsis()), bar(j), j.progress().flatMap(p -> p.detail()).orElse("")));
        }
        case WAITING, QUEUED -> waiting++;
        default -> done++;
      }
    }
    lines.add(String.format(Locale.ROOT, "  %d/%d done, %d running, %d waiting", done, jobs.size(), running, waiting));
    lines.forEach(out::println);
    liveLines = lines.size();
    out.flush();
  }

  private void clearLive() {
    if (mode == Mode.LIVE && liveLines > 0) {
      out.print("\033[" + liveLines + "A\033[J");
      liveLines = 0;
    }
  }

  private String bar(Job job) {
    double pct = job.progress().flatMap(p -> p.percent().isPresent() ? java.util.Optional.of(p.percent().getAsDouble()) : java.util.Optional.empty()).orElse(-1.0);
    if (pct < 0) {
      return "[" + " ".repeat(BAR_WIDTH) + "]  " + glyphs.ellipsis() + "  ";
    }
    int filled = (int) Math.round(pct / 100 * BAR_WIDTH);
    return "[" + glyphs.barFull().repeat(filled) + glyphs.barEmpty().repeat(BAR_WIDTH - filled) + "] " + String.format(Locale.ROOT, "%5.1f%%", pct);
  }

  private String throttledProgress(String key, Job job) {
    long now = System.nanoTime();
    Long last = lastLine.get(key);
    if (last != null && now - last < LINE_PROGRESS_INTERVAL_NANOS) {
      return null;
    }
    lastLine.put(key, now);
    String pct = job.progress().flatMap(p -> p.percent().isPresent()
        ? java.util.Optional.of(String.format(Locale.ROOT, "%5.1f%%", p.percent().getAsDouble())) : java.util.Optional.empty()).orElse("");
    return "  " + key + "  " + pct + "  " + job.progress().flatMap(p -> p.detail()).orElse("");
  }

  private static String key(Job job) {
    return job.spec().labels().getOrDefault(JobFileCompiler.KEY_LABEL, job.spec().name());
  }

  private static String attempt(Job job) {
    return job.attempt() > 1 ? "  (attempt " + job.attempt() + ")" : "";
  }

  private static String elapsed(Job job) {
    if (job.startedAt().isEmpty()) {
      return "";
    }
    Duration d = Duration.between(job.startedAt().get(), job.finishedAt().orElse(job.updatedAt()));
    return Durations.clock(d);
  }

  private static String truncate(String s, int max, String ellipsis) {
    return s.length() <= max ? s : ellipsis + s.substring(s.length() - max + ellipsis.length());
  }
}
