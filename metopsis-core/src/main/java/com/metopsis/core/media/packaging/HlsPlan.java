package com.metopsis.core.media.packaging;

import com.metopsis.core.probe.VideoStream;
import com.metopsis.core.hls.MasterPlaylist;
import com.metopsis.core.media.Requirements;
import com.metopsis.core.media.ladder.VideoRendition;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/**
 * Everything needed to package one title: what will be produced, what FFmpeg must support, and the
 * ordered steps. Pure data, so it can be inspected, logged, persisted with a job, or shown in a UI
 * dry run before anything runs.
 *
 * @param sourceVideo the video stream the ladder is made from; empty when no video is packaged
 * @param masterPlaylist the master the plan writes; empty when it merges into an existing one
 *     ({@link MasterMode#MERGE}: see the {@link PackagingStep.UpdateMaster} step)
 * @param warnings things the planner chose to skip or approximate (bitmap subtitles, ...)
 */
public record HlsPlan(
    HlsRequest request,
    Optional<VideoStream> sourceVideo,
    Optional<Duration> duration,
    List<VideoRendition> video,
    List<AudioRendition> audio,
    List<SubtitleRendition> subtitles,
    Optional<MasterPlaylist> masterPlaylist,
    Requirements requirements,
    List<PackagingStep> steps,
    List<String> warnings) {

  public static final String MASTER_PLAYLIST = "master.m3u8";

  public HlsPlan {
    Objects.requireNonNull(request);
    Objects.requireNonNull(sourceVideo);
    Objects.requireNonNull(duration);
    video = List.copyOf(video);
    audio = List.copyOf(audio);
    subtitles = List.copyOf(subtitles);
    Objects.requireNonNull(masterPlaylist);
    Objects.requireNonNull(requirements);
    steps = List.copyOf(steps);
    warnings = List.copyOf(warnings);
  }

  public Path masterPlaylistPath() {
    return request.outputDirectory().resolve(MASTER_PLAYLIST);
  }
}
