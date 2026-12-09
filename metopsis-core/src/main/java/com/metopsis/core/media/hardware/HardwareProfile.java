package com.metopsis.core.media.hardware;

import com.metopsis.core.command.GlobalOptions;
import com.metopsis.core.command.Input;
import com.metopsis.core.command.Output;
import com.metopsis.core.filter.Filter;
import com.metopsis.core.media.EncoderSpeed;
import com.metopsis.core.media.Requirements;
import com.metopsis.core.media.VideoCodec;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * Where decoding, filtering and encoding happen. Each profile decides, as one consistent unit, the
 * decoder flags, the frame memory (system or GPU), the scaler and deinterlacer that can read that
 * memory, and the encoder. Mixing those up (a CPU {@code scale} on CUDA frames, {@code -pix_fmt} on
 * a zero-copy pipeline) is the classic way FFmpeg pipelines break; a profile makes it impossible.
 *
 * <p>Hardware decoding fails for codecs the GPU cannot decode. Zero-copy profiles then have no
 * software fallback, because downstream filters expect GPU frames; disable zero-copy
 * ({@code Nvenc.withZeroCopy(false)}) for sources of unknown provenance.
 */
public sealed interface HardwareProfile permits Cpu, Nvenc, Vaapi, Qsv, VideoToolbox {

  static Cpu cpu() {
    return new Cpu(EncoderSpeed.BALANCED);
  }

  static Nvenc nvenc() {
    return new Nvenc(0, EncoderSpeed.BALANCED, true);
  }

  static Vaapi vaapi() {
    return new Vaapi(Vaapi.DEFAULT_DEVICE, EncoderSpeed.BALANCED);
  }

  static Qsv qsv() {
    return new Qsv(EncoderSpeed.BALANCED);
  }

  static VideoToolbox videoToolbox() {
    return new VideoToolbox(EncoderSpeed.BALANCED);
  }

  /** Short identifier for logs and job metadata, e.g. {@code nvenc}. */
  String name();

  EncoderSpeed speed();

  /** Device initialization, if the platform needs it. */
  default GlobalOptions configureGlobal(GlobalOptions global) {
    return global;
  }

  /** Decoder flags on the source input. */
  default Input configureInput(Input input) {
    return input;
  }

  /**
   * Filters applied once to the decoded source before the ladder split: deinterlacing, then tone
   * mapping.
   *
   * @throws com.metopsis.core.media.MediaPlanningException if the profile cannot handle the source
   */
  default List<Filter> preprocess(SourceTraits traits) {
    List<Filter> filters = new ArrayList<>();
    if (traits.interlaced()) {
      filters.add(deinterlacer());
    }
    if (traits.hdr()) {
      filters.addAll(toneMapToSdr());
    }
    return filters;
  }

  /** The deinterlacer that reads this profile's frames, emitting one frame per frame. */
  Filter deinterlacer();

  /**
   * HDR to SDR tone mapping.
   *
   * @throws com.metopsis.core.media.MediaPlanningException unless the profile implements it
   */
  default List<Filter> toneMapToSdr() {
    throw Tonemap.unsupported(name());
  }

  /** Scaling to {@code width}×{@code height}, ending in a pixel format the encoder accepts. */
  List<Filter> scale(int width, int height);

  /** The hardware acceleration ({@code -hwaccel}) the profile decodes with, if any. */
  Optional<String> hardwareAcceleration();

  /** The encoder for {@code codec}: {@code <codec>_<name>} unless the profile says otherwise. */
  default String encoder(VideoCodec codec) {
    return codec.hardwareEncoder(name());
  }

  /**
   * Options common to all renditions: preset, profile, rate-control mode, IDR forcing, codec tag.
   * Per-rendition bitrates are added by the packaging recipe.
   */
  default Output configureEncoder(Output output, VideoCodec codec) {
    Output o = encoderOptions(output.videoCodec(encoder(codec)));
    return switch (codec) {
      case H264 -> o.option("-profile:v", "high");
      case HEVC -> o.option("-profile:v", "main").option("-tag:v", "hvc1");
      case AV1 -> o;
    };
  }

  /** The profile's own encoder options, written before the codec profile and tag. */
  default Output encoderOptions(Output output) {
    return output;
  }

  /** Whether {@code -maxrate}/{@code -bufsize} (VBV) are honoured for {@code codec}. */
  default boolean supportsVbv(VideoCodec codec) {
    return true;
  }

  /** The option that pins the codec level, if the encoder exposes one in the {@code 4.0} form. */
  default Optional<String> levelOption(VideoCodec codec) {
    return Optional.empty();
  }

  /** Encoders, filters and hardware accelerations this profile needs for {@code codec}. */
  default Requirements requirements(VideoCodec codec, SourceTraits traits) {
    Requirements r = Requirements.none().withEncoder(encoder(codec)).withFilters("split", "setsar");
    for (Filter f : scale(2, 2)) {
      r = r.withFilters(f.name());
    }
    if (traits.interlaced()) {
      r = r.withFilters(deinterlacer().name());
    }
    return hardwareAcceleration().map(r::withHardwareAcceleration).orElse(r);
  }
}
