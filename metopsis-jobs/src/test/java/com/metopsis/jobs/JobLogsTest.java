package com.metopsis.jobs;

import static org.junit.jupiter.api.Assertions.assertEquals;

import com.metopsis.core.command.LogLevel;
import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.Test;

class JobLogsTest {

  private static final Instant T = Instant.parse("2026-12-06T10:00:00Z");

  @Test
  void keepsTheLastLinesPerJobWithStableSequences() {
    JobLogs logs = new JobLogs(2, 10);
    JobId id = JobId.random();
    for (int i = 1; i <= 4; i++) {
      logs.append(id, 1, T, LogLevel.INFO, "line " + i);
    }
    assertEquals(List.of(3L, 4L), logs.after(id, 0).stream().map(JobLogLine::sequence).toList());
    assertEquals(List.of("line 4"), logs.after(id, 3).stream().map(JobLogLine::message).toList());
  }

  @Test
  void evictsTheLeastRecentlyWrittenJob() {
    JobLogs logs = new JobLogs(10, 2);
    JobId a = JobId.random();
    JobId b = JobId.random();
    JobId c = JobId.random();
    logs.append(a, 1, T, LogLevel.INFO, "a");
    logs.append(b, 1, T, LogLevel.INFO, "b");
    logs.append(a, 1, T, LogLevel.INFO, "a again"); // a is now more recent than b
    logs.append(c, 1, T, LogLevel.INFO, "c");
    assertEquals(2, logs.after(a, 0).size());
    assertEquals(List.of(), logs.after(b, 0));
    assertEquals(1, logs.after(c, 0).size());
  }

  @Test
  void readingALogDoesNotKeepItsJobAlive() {
    JobLogs logs = new JobLogs(10, 2);
    JobId old = JobId.random();
    JobId running = JobId.random();
    logs.append(old, 1, T, LogLevel.INFO, "old");
    logs.append(running, 1, T, LogLevel.INFO, "running");
    logs.after(old, 0); // a UI polling the old job's log
    logs.append(JobId.random(), 1, T, LogLevel.INFO, "new");
    assertEquals(List.of(), logs.after(old, 0));
    assertEquals(1, logs.after(running, 0).size());
  }
}
