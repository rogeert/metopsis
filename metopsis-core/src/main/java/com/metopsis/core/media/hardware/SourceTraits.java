package com.metopsis.core.media.hardware;

import com.metopsis.core.probe.VideoStream;

/** Properties of the source that change the processing chain. */
public record SourceTraits(boolean interlaced, boolean hdr) {

  public static SourceTraits of(VideoStream stream) {
    return new SourceTraits(stream.isInterlaced(), stream.isHdr());
  }
}
