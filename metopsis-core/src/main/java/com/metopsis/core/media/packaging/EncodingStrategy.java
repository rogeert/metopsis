package com.metopsis.core.media.packaging;

import com.metopsis.core.command.FFmpegCommand;
import com.metopsis.core.filter.Filter;
import com.metopsis.core.filter.FilterChain;
import com.metopsis.core.filter.FilterGraph;
import com.metopsis.core.filter.Filters;
import com.metopsis.core.media.ladder.VideoRendition;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/** How the video and audio renditions are grouped into FFmpeg processes ({@link PackagingStrategy}). */
sealed interface EncodingStrategy {

  List<PackagingStep> steps(RenditionCommands commands, List<VideoRendition> video, List<AudioRendition> audio);

  static EncodingStrategy of(PackagingStrategy strategy) {
    return switch (strategy) {
      case SINGLE_PASS -> new SinglePass();
      case PER_RENDITION -> new PerRendition();
    };
  }

  /** One FFmpeg process: decode once, split, one HLS output per rendition. */
  record SinglePass() implements EncodingStrategy {

    @Override
    public List<PackagingStep> steps(RenditionCommands commands, List<VideoRendition> video, List<AudioRendition> audio) {
      return List.of(video.isEmpty() ? audioOnly(commands, audio) : withVideo(commands, video, audio));
    }

    private static PackagingStep audioOnly(RenditionCommands commands, List<AudioRendition> audio) {
      FFmpegCommand command = commands.plainCommand();
      List<Path> dirs = new ArrayList<>();
      for (AudioRendition a : audio) {
        command = command.output(commands.audioOutput(a));
        dirs.add(commands.writeDir(commands.layout().dir(a)));
      }
      return new PackagingStep.Encode(
          "encode", "Encode " + audio.size() + " audio " + (audio.size() == 1 ? "rendition" : "renditions") + " in one pass",
          PackagingStep.Kind.AUDIO, command, dirs, commands.duration(), List.of());
    }

    private static PackagingStep withVideo(RenditionCommands commands, List<VideoRendition> video, List<AudioRendition> audio) {
      FFmpegCommand command = commands.videoCommand().filterGraph(new FilterGraph(chains(commands, video)));
      List<Path> dirs = new ArrayList<>();
      for (int i = 0; i < video.size(); i++) {
        command = command.output(commands.videoOutput(video.get(i), "v" + i));
        dirs.add(commands.writeDir(commands.layout().dir(video.get(i))));
      }
      for (AudioRendition a : audio) {
        command = command.output(commands.audioOutput(a));
        dirs.add(commands.writeDir(commands.layout().dir(a)));
      }
      return new PackagingStep.Encode(
          "encode", "Encode " + video.size() + " video and " + audio.size() + " audio renditions in one pass",
          PackagingStep.Kind.VIDEO, command, dirs, commands.duration(), List.of());
    }

    /** One rendition: a single chain. Several: preprocess once, split, then one chain each. */
    private static List<FilterChain> chains(RenditionCommands commands, List<VideoRendition> video) {
      if (video.size() == 1) {
        return List.of(commands.scaled(commands.fromSource(), commands.preprocess(), video.getFirst(), "v0"));
      }
      List<String> splits = new ArrayList<>();
      for (int i = 0; i < video.size(); i++) {
        splits.add("s" + i);
      }
      FilterChain head = commands.fromSource();
      for (Filter f : commands.preprocess()) {
        head = head.then(f);
      }
      List<FilterChain> chains = new ArrayList<>();
      chains.add(head.then(Filters.split(video.size())).to(splits.toArray(String[]::new)));
      for (int i = 0; i < video.size(); i++) {
        chains.add(commands.scaled(FilterChain.from(splits.get(i)), List.of(), video.get(i), "v" + i));
      }
      return chains;
    }
  }

  /** One FFmpeg process per rendition: independent steps, run in parallel by the job engine. */
  record PerRendition() implements EncodingStrategy {

    @Override
    public List<PackagingStep> steps(RenditionCommands commands, List<VideoRendition> video, List<AudioRendition> audio) {
      List<PackagingStep> steps = new ArrayList<>();
      for (VideoRendition v : video) {
        FFmpegCommand command =
            commands.videoCommand()
                .filterGraph(FilterGraph.of(commands.scaled(commands.fromSource(), commands.preprocess(), v, "v")))
                .output(commands.videoOutput(v, "v"));
        steps.add(
            new PackagingStep.Encode(
                "video-" + v.name(), "Encode video " + v.width() + "x" + v.height() + " @ " + v.bitrateKbps() + " kbps",
                PackagingStep.Kind.VIDEO, command, List.of(commands.writeDir(commands.layout().dir(v))), commands.duration(), List.of()));
      }
      for (AudioRendition a : audio) {
        steps.add(
            new PackagingStep.Encode(
                "audio-" + a.name(), "Encode audio " + a.displayName(), PackagingStep.Kind.AUDIO,
                commands.plainCommand().output(commands.audioOutput(a)), List.of(commands.writeDir(commands.layout().dir(a))), commands.duration(), List.of()));
      }
      return steps;
    }
  }
}
