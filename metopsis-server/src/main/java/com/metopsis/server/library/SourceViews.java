package com.metopsis.server.library;

import com.metopsis.server.api.view.SourceView;
import com.metopsis.server.api.view.StreamKind;
import com.metopsis.server.api.view.StreamView;
import com.metopsis.server.api.view.TitleKind;
import com.metopsis.server.api.view.TitleView;
import com.metopsis.core.probe.AudioStream;
import com.metopsis.core.probe.OtherStream;
import com.metopsis.core.probe.ProbeResult;
import com.metopsis.core.probe.Rational;
import com.metopsis.core.probe.StreamHeader;
import com.metopsis.core.probe.StreamInfo;
import com.metopsis.core.probe.SubtitleStream;
import com.metopsis.core.probe.VideoStream;
import com.metopsis.server.library.MediaIdentity;
import com.metopsis.core.media.extract.StreamExtraction;
import com.metopsis.core.media.packaging.HlsPlanner;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/** Probe results and guessed titles as API views. */
final class SourceViews {

  private SourceViews() {}

  static SourceView source(String root, String path, Path file, ProbeResult probe, Optional<TitleView> title) {
    Map<StreamKind, Integer> positions = new EnumMap<>(StreamKind.class);
    List<StreamView> streams = new ArrayList<>();
    for (StreamInfo s : probe.streams()) {
      if (s instanceof VideoStream v && v.isAttachedPicture()) {
        // cover art is a "video" stream to FFprobe, but not to an HLS planner or a viewer
        streams.add(stream(s, StreamKind.OTHER, positions.merge(StreamKind.OTHER, 1, Integer::sum)));
        continue;
      }
      StreamKind kind = kindOf(s);
      streams.add(stream(s, kind, positions.merge(kind, 1, Integer::sum)));
    }
    return new SourceView(
        root,
        path,
        file.toString(),
        probe.format().formatLongName().orElse(probe.format().formatName()),
        probe.duration().map(d -> d.toMillis()).orElse(null),
        boxed(probe.format().sizeBytes()),
        boxed(probe.format().bitRate()),
        streams,
        title.orElse(null));
  }

  private static StreamView stream(StreamInfo s, StreamKind kind, int position) {
    StreamHeader h = s.header();
    Optional<String> language = h.language();
    Integer channels = null;
    String layout = null;
    Integer sampleRate = null;
    Integer width = null;
    Integer height = null;
    Double frameRate = null;
    boolean hdr = false;
    boolean text = false;
    boolean packageable = false;
    switch (s) {
      case VideoStream v -> {
        width = v.width();
        height = v.height();
        frameRate = v.frameRate().map(Rational::toDouble).orElse(null);
        hdr = v.isHdr();
        packageable = kind == StreamKind.VIDEO;
      }
      case AudioStream a -> {
        channels = a.channels().isPresent() ? a.channels().getAsInt() : null;
        layout = a.channelLayout().orElse(null);
        sampleRate = a.sampleRate().isPresent() ? a.sampleRate().getAsInt() : null;
        packageable = true;
      }
      case SubtitleStream t -> {
        text = t.isTextBased();
        packageable = text;
      }
      case OtherStream o -> {}
    }
    String folder = kind == StreamKind.AUDIO || kind == StreamKind.SUBTITLE ? HlsPlanner.languageFolder(language).orElse(null) : null;
    return new StreamView(
        h.index(),
        kind,
        position,
        h.codecName().orElse("unknown"),
        h.codecLongName().orElse(null),
        language.orElse(null),
        h.title().orElse(null),
        h.isDefault(),
        h.isForced(),
        channels,
        layout,
        sampleRate,
        width,
        height,
        frameRate,
        hdr,
        text,
        boxed(h.bitRate()),
        StreamExtraction.defaultExtension(s),
        folder,
        packageable);
  }

  private static StreamKind kindOf(StreamInfo s) {
    return switch (s) {
      case VideoStream v -> StreamKind.VIDEO;
      case AudioStream a -> StreamKind.AUDIO;
      case SubtitleStream t -> StreamKind.SUBTITLE;
      case OtherStream o -> StreamKind.OTHER;
    };
  }

  static TitleView title(MediaIdentity identity) {
    return switch (identity) {
      case MediaIdentity.Movie m -> new TitleView(TitleKind.MOVIE, m.title(), year(m.year()), null, null, null);
      case MediaIdentity.Episode e -> new TitleView(TitleKind.EPISODE, e.title().orElse(null), year(e.year()), e.show(), e.season(), e.episode());
    };
  }

  private static Integer year(java.util.OptionalInt year) {
    return year.isPresent() ? year.getAsInt() : null;
  }

  private static Long boxed(java.util.OptionalLong value) {
    return value.isPresent() ? value.getAsLong() : null;
  }
}
