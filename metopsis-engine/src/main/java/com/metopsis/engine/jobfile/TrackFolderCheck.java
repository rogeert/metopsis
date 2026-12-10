package com.metopsis.engine.jobfile;

import com.metopsis.core.hls.MasterPlaylist;
import com.metopsis.core.hls.MasterUpdate;
import com.metopsis.core.hls.PlaylistParser;
import com.metopsis.core.hls.Rendition;
import com.metopsis.core.media.packaging.HlsPlan;
import com.metopsis.core.media.packaging.MasterMode;
import com.metopsis.engine.jobfile.JobFile.JobDefinition;
import com.metopsis.engine.jobfile.JobFile.TaskDefinition;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * A track added to a package must not take a folder the package already has: the encode would
 * overwrite that track's segments before the master is merged. The package is what is on disk
 * (when it exists at compile time) plus what the other jobs of the file write into the same
 * folder. {@code replace: true} allows replacing a track on disk or one a {@code hls} job makes;
 * two jobs of one file adding the same folder would race, and are always refused. So is a track
 * job that does not wait for the job of the file writing its package: it would find no master
 * to update, or have its tracks dropped when that job writes the master after it.
 */
final class TrackFolderCheck {

  private TrackFolderCheck() {}

  static void check(JobFile file, Map<String, HlsPlan> plans, List<Problem> problems) {
    Map<String, List<String>> dependencies = new HashMap<>();
    file.jobs().forEach(j -> dependencies.put(j.id(), j.dependsOn()));
    for (JobDefinition job : file.jobs()) {
      if (!(job.task() instanceof TaskDefinition.HlsTracks tracks) || !plans.containsKey(job.id())) {
        continue;
      }
      HlsPlan plan = plans.get(job.id());
      Path packageDir = plan.request().outputDirectory();
      String at = "jobs[" + job.id() + "].task";
      Map<String, String> taken = new LinkedHashMap<>();
      Path master = packageDir.resolve(HlsPlan.MASTER_PLAYLIST);
      if (Files.exists(master)) {
        try {
          MasterPlaylist onDisk = PlaylistParser.parseMaster(Files.readString(master));
          if (!plan.audio().isEmpty()) {
            MasterUpdate.requireMergeable(onDisk, Rendition.Type.AUDIO);
          }
          if (!plan.subtitles().isEmpty()) {
            MasterUpdate.requireMergeable(onDisk, Rendition.Type.SUBTITLES);
          }
          onDisk.renditions().forEach(r -> taken.put(folderKey(folderOf(r.uri())), "the package on disk"));
        } catch (IOException | IllegalArgumentException e) {
          problems.add(new Problem(at + ".output", master + " cannot be extended: " + e.getMessage()));
          continue;
        }
      }
      Map<String, String> racing = new LinkedHashMap<>();
      plans.forEach((otherId, other) -> {
        if (!otherId.equals(job.id()) && other.request().outputDirectory().equals(packageDir)) {
          Map<String, String> into = other.request().master() == MasterMode.MERGE ? racing : taken;
          folders(other).forEach(f -> into.put(folderKey(f), "job '" + otherId + "'"));
          if (other.request().master() == MasterMode.WRITE && !waitsFor(job.id(), otherId, dependencies)) {
            problems.add(
                new Problem(
                    "jobs[" + job.id() + "].dependsOn",
                    "job '" + otherId + "' writes the package this job adds to: add it to dependsOn, so the tracks are added"
                        + " once the package is written"));
          }
        }
      });
      for (String folder : folders(plan)) {
        String key = folderKey(folder);
        if (racing.containsKey(key)) {
          problems.add(new Problem(at, folder + " is also added by " + racing.get(key) + "; give one of them another name (name: ...)"));
        } else if (taken.containsKey(key) && !tracks.replace()) {
          problems.add(
              new Problem(
                  at,
                  folder + " is already in the package (" + taken.get(key) + "): add this track beside it with name: "
                      + folder.substring(folder.indexOf('/') + 1) + "-2, or set replace: true to re-encode it"));
        }
      }
    }
  }

  /** Whether job {@code id} runs after {@code other}: directly or through the jobs it depends on. */
  private static boolean waitsFor(String id, String other, Map<String, List<String>> dependencies) {
    Deque<String> todo = new ArrayDeque<>(dependencies.getOrDefault(id, List.of()));
    Set<String> seen = new HashSet<>();
    while (!todo.isEmpty()) {
      String next = todo.pop();
      if (next.equals(other)) {
        return true;
      }
      if (seen.add(next)) {
        todo.addAll(dependencies.getOrDefault(next, List.of()));
      }
    }
    return false;
  }

  /** {@code audio/it}, {@code sub/it-forced}: the folders a plan writes tracks into. */
  private static List<String> folders(HlsPlan plan) {
    List<String> out = new ArrayList<>();
    plan.audio().forEach(a -> out.add("audio/" + a.name()));
    plan.subtitles().forEach(s -> out.add("sub/" + s.name()));
    return out;
  }

  /** Folders compared ignoring case: {@code audio/IT} and {@code audio/it} are one on Windows and macOS. */
  private static String folderKey(String folder) {
    return folder.toLowerCase(Locale.ROOT);
  }

  private static String folderOf(String uri) {
    int slash = uri.lastIndexOf('/');
    return slash < 0 ? uri : uri.substring(0, slash);
  }
}
