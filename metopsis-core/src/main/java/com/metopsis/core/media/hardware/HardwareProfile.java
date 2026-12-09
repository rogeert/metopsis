package com.metopsis.core.media.hardware;

import com.metopsis.core.command.GlobalOptions;
import com.metopsis.core.command.Input;
import com.metopsis.core.command.Output;
import com.metopsis.core.filter.Filter;
import com.metopsis.core.media.EncoderSpeed;
import com.metopsis.core.media.Requirements;
import com.metopsis.core.media.VideoCodec;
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
   * Filters applied once to the decoded source before the ladder split: deinterlacing and tone
   * mapping.
   *
   * @throws com.metopsis.core.media.MediaPlanningException if the profile cannot handle the source
   */
  List<Filter> preprocess(SourceTraits traits);

  /** Scaling to {@code width}×{@code height}, ending in a pixel format the encoder accepts. */
  List<Filter> scale(int width, int height);

  /** The encoder for {@code codec}. */
  String encoder(VideoCodec codec);

  /**
   * Options common to all renditions: preset, profile, rate-control mode, IDR forcing, codec tag.
   * Per-rendition bitrates are added by the packaging recipe.
   */
  Output configureEncoder(Output output, VideoCodec codec);

  /** Whether {@code -maxrate}/{@code -bufsize} (VBV) are honoured for {@code codec}. */
  default boolean supportsVbv(VideoCodec codec) {
    return true;
  }

  /** The option that pins the codec level, if the encoder exposes one in the {@code 4.0} form. */
  default Optional<String> levelOption(VideoCodec codec) {
    return Optional.empty();
  }

  /** Encoders, filters and hardware accelerations this profile needs for {@code codec}. */
  Requirements requirements(VideoCodec codec, SourceTraits traits);
}
