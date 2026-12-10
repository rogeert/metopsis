package com.metopsis.core.media.extract;

import com.metopsis.core.command.Output;
import com.metopsis.core.media.MediaPlanningException;
import com.metopsis.core.media.Requirements;
import com.metopsis.core.probe.AudioStream;
import com.metopsis.core.probe.SubtitleStream;
import com.metopsis.core.probe.VideoStream;
import java.util.Locale;

/**
 * How one kind of stream is written into a {@link Container}: copied, re-encoded or converted, or
 * refused with what would work.
 */
sealed interface Extractor {

  /**
   * @param output the output with the stream mapped and the muxer set
   * @param what the stream, for messages: {@code stream 2 (ac3 ita)}
   */
  Extraction extract(Output output, Container container, StreamExtraction.Request request, String codec, String what);

  /** The output's codec settings, what FFmpeg must support, and a dry-run description. */
  record Extraction(Output output, Requirements requirements, String description) {}

  /** Only audio can be re-encoded: anything else is copied. */
  static void requireCopy(StreamExtraction.Request request, String kind) {
    if (request.codec() != StreamExtraction.Codec.COPY) {
      throw new MediaPlanningException("codec " + request.codec().name().toLowerCase(Locale.ROOT) + " is for audio; " + kind + " is copied");
    }
  }

  /** Video is always copied: re-encoding is what {@code hls} jobs are for. */
  record VideoExtractor(VideoStream stream) implements Extractor {
    @Override
    public Extraction extract(Output output, Container container, StreamExtraction.Request request, String codec, String what) {
      requireCopy(request, "video");
      if (stream.isAttachedPicture()) {
        throw new MediaPlanningException(what + " is cover art, not a video track");
      }
      container.requireVideoCopy(codec, what);
      Output o = output.videoCodec("copy");
      if (codec.equals("hevc") && container.isAppleMp4()) {
        // Apple players play HEVC in MP4 only as hvc1; a copy keeps the source's hev1 otherwise
        o = o.option("-tag:v", "hvc1");
      }
      return new Extraction(o, Requirements.none(), what + " copied into ." + container.extension());
    }
  }

  /** Audio is copied, or re-encoded to AAC for players that cannot decode the original. */
  record AudioExtractor(AudioStream stream) implements Extractor {
    @Override
    public Extraction extract(Output output, Container container, StreamExtraction.Request request, String codec, String what) {
      String ext = container.extension();
      if (request.codec() == StreamExtraction.Codec.COPY) {
        container.requireAudioCopy(codec, what);
        return new Extraction(output.audioCodec("copy"), Requirements.none(), what + " copied into ." + ext);
      }
      if (!container.takesAac()) {
        throw new MediaPlanningException("AAC goes into " + Container.list(Container.AAC_CONTAINERS) + ", not ." + ext);
      }
      int kbps = request.bitrateKbps().orElse(stream.channels().orElse(2) > 2 ? 384 : 192);
      return new Extraction(
          output.audioCodec("aac").audioBitrate(kbps + "k"), Requirements.none().withEncoder("aac"),
          what + " encoded to AAC " + kbps + " kb/s in ." + ext);
    }
  }

  /**
   * Text subtitles are converted to the extension's format; image subtitles (PGS, VobSub) can only
   * be copied, since turning them into text needs OCR.
   */
  record SubtitleExtractor(SubtitleStream stream) implements Extractor {
    @Override
    public Extraction extract(Output output, Container container, StreamExtraction.Request request, String codec, String what) {
      requireCopy(request, "subtitles");
      String ext = container.extension();
      if (container.textEncoder().isPresent()) {
        if (!stream.isTextBased()) {
          throw new MediaPlanningException(
              what + " is an image subtitle: turning it into ." + ext + " needs OCR, which Metopsis does not do; extract it to "
                  + (codec.equals("hdmv_pgs_subtitle") ? ".sup or .mks" : ".mks"));
        }
        String encoder = container.textEncoder().get();
        return new Extraction(output.subtitleCodec(encoder), Requirements.none().withEncoder(encoder), what + " written as ." + ext);
      }
      if (ext.equals("sup")) {
        if (!codec.equals("hdmv_pgs_subtitle")) {
          throw new MediaPlanningException(
              ".sup holds PGS subtitles only; " + what + " goes into " + (stream.isTextBased() ? ".srt, .vtt, .ass or .mks" : ".mks"));
        }
        return new Extraction(output.subtitleCodec("copy"), Requirements.none(), what + " copied into .sup");
      }
      if (container.isMatroska()) {
        if (MatroskaSubtitles.holds(codec)) {
          return new Extraction(output.subtitleCodec("copy"), Requirements.none(), what + " copied into ." + ext);
        }
        if (stream.isTextBased()) {
          return new Extraction(output.subtitleCodec("srt"), Requirements.none().withEncoder("srt"), what + " converted to SubRip in ." + ext);
        }
        throw new MediaPlanningException(what + " cannot be stored in Matroska");
      }
      throw new MediaPlanningException("subtitles go into .srt, .vtt, .ass, .sup (PGS) or .mks, not ." + ext);
    }
  }

  /** Subtitle codecs Matroska holds as they are, image ones included. */
  final class MatroskaSubtitles {
    private static final java.util.Set<String> CODECS =
        java.util.Set.of("subrip", "ass", "ssa", "webvtt", "hdmv_pgs_subtitle", "dvd_subtitle", "dvb_subtitle");

    private MatroskaSubtitles() {}

    static boolean holds(String codec) {
      return CODECS.contains(codec);
    }
  }
}
