---
sidebar_position: 4
title: HLS packaging
---

# HLS packaging

Packaging happens in two parts:

1. **`HlsPlanner.plan(probe, request)` is pure.** From the probe of the source and your request, it
   computes:
   - the renditions (fitted ladder, bitrates, VBV, codec levels);
   - the audio and subtitle tracks;
   - warnings;
   - the encoders the plan needs;
   - a DAG of steps (FFmpeg commands and playlist writes).
2. **`HlsPackager.of(ffmpeg).run(plan)` runs those steps in-process.** You can also hand them to the
   engine instead (see [HLS through the engine](../engine/hls-jobs)).

```java title="Packaging.java"
import com.metopsis.core.FFmpeg;
import com.metopsis.core.FFmpegBinary;
import com.metopsis.core.FFprobe;
import com.metopsis.core.execution.Progress;
import com.metopsis.core.media.VideoCodec;
import com.metopsis.core.media.hardware.HardwareProfile;
import com.metopsis.core.media.packaging.AudioSettings;
import com.metopsis.core.media.packaging.HlsPackager;
import com.metopsis.core.media.packaging.HlsPlan;
import com.metopsis.core.media.packaging.HlsPlanner;
import com.metopsis.core.media.packaging.HlsRequest;
import com.metopsis.core.media.packaging.PackagingListener;
import com.metopsis.core.media.packaging.PackagingStep;
import com.metopsis.core.media.packaging.PackagingStrategy;
import java.nio.file.Path;
import java.time.Duration;

public class Packaging {
  public static void main(String[] args) throws InterruptedException {
    Path source = Path.of(args[0]);
    Path out = Path.of(args[1]);
    FFmpegBinary binary = FFmpegBinary.locate();

    // 1. plan: pure, no FFmpeg runs
    HlsPlan plan = HlsPlanner.plan(FFprobe.of(binary).probe(source),
        HlsRequest.of(source, out)
            .withHardware(HardwareProfile.cpu())
            .withCodec(VideoCodec.H264)
            .withAudio(AudioSettings.defaults().withLanguages("ita", "eng"))
            .withSegmentDuration(Duration.ofSeconds(6))
            .withStrategy(PackagingStrategy.SINGLE_PASS));

    plan.video().forEach(r -> System.out.println(r.name() + ": " + r.width() + "x" + r.height() + ", " + r.bitrateKbps() + " kb/s, " + r.level().codecs()));
    plan.warnings().forEach(w -> System.out.println("warning: " + w));
    plan.requirements().requireSatisfiedBy(binary.capabilities());   // fail early on a build without libx264

    // 2. run it here (or hand plan.steps() to the engine)
    Path master = HlsPackager.of(FFmpeg.of(binary)).run(plan, new PackagingListener() {
      @Override public void stepStarted(PackagingStep step) { System.out.println("start " + step.id()); }
      @Override public void progress(PackagingStep.Encode step, Progress progress) {
        plan.duration().ifPresent(d -> progress.percentOf(d).ifPresent(pct -> System.out.printf("%s %.0f%%%n", step.id(), pct)));
      }
    });
    System.out.println("master playlist: " + master);
  }
}
```

## The request

| Method | Default | Meaning |
|---|---|---|
| `withHardware(HardwareProfile.cpu() \| nvenc() \| vaapi() \| qsv() \| videoToolbox())` | `cpu()` | The profile owns decode flags, frame memory, scaler, deinterlacer and encoder together, so zero-copy GPU pipelines stay zero-copy |
| `withCodec(VideoCodec.H264 \| HEVC \| AV1)` | `H264` | Bitrates scale with the codec (HEVC ×0.6, AV1 ×0.5) |
| `withAudio(AudioSettings.defaults().withLanguages(..).withBitrate(..))` | every track | Which audio languages to keep, and their AAC bitrate |
| `withSegmentDuration(Duration)` | 6 s | Key frames are forced on segment boundaries, so renditions stay aligned |
| `withSegmentFormat(..)` | fMP4 | fMP4 (`init.mp4` + `.m4s`) or MPEG-TS |
| `withStrategy(PackagingStrategy.SINGLE_PASS \| PER_RENDITION)` | | One decode split into N outputs, or one step per rendition that can run in parallel. The output is identical |
| `withVideo(false)` | `true` | An audio-only package |
| `withEncryption(HlsEncryption.aes128(keyStore))` | none | AES-128 segments (see below) |

The ladder **never upscales**. It keeps the display aspect ratio (anamorphic sources included) and scales
bitrates with the picture area actually used.

## Output layout

```
out/master.m3u8
out/video/720p/playlist.m3u8, init.mp4, segment_00000.m4s ...
out/audio/it/…   out/audio/en/…
out/sub/it/playlist.m3u8, it.vtt          (forced: sub/it-forced)
```

**The master playlist is written from the plan, not by FFmpeg.** As a result, language tags, names, default
and forced flags, audio and subtitle groups, and `CODECS` are always consistent.

## Adding tracks to an existing package, and encryption

```java title="AddTracks.java"
import com.metopsis.core.FFmpeg;
import com.metopsis.core.FFmpegBinary;
import com.metopsis.core.FFprobe;
import com.metopsis.core.media.packaging.HlsContent;
import com.metopsis.core.media.packaging.HlsEncryption;
import com.metopsis.core.media.packaging.HlsPackager;
import com.metopsis.core.media.packaging.HlsPlan;
import com.metopsis.core.media.packaging.HlsPlanner;
import com.metopsis.core.media.packaging.HlsRequest;
import java.nio.file.Path;

public class AddTracks {
  public static void main(String[] args) throws InterruptedException {
    FFmpegBinary binary = FFmpegBinary.locate();
    FFprobe ffprobe = FFprobe.of(binary);
    HlsPackager packager = HlsPackager.of(FFmpeg.of(binary));

    // an encrypted package: AES-128 segments, the key written to a key store outside the media root
    Path movie = Path.of("/media/in/heat.mkv");
    Path pkg = Path.of("/media/hls/heat");
    HlsPlan encrypted = HlsPlanner.plan(ffprobe.probe(movie),
        HlsRequest.of(movie, pkg).withEncryption(HlsEncryption.aes128(Path.of("/srv/keys"))));
    packager.run(encrypted);

    // later: add a dub to the same package; the master playlist is merged in place
    Path dub = Path.of("/media/in/heat.ita.ac3");
    HlsPlan added = HlsPlanner.plan(ffprobe.probe(dub), HlsRequest.addTracks(dub, pkg, HlsContent.AUDIO));
    packager.run(added);
  }
}
```

### Adding tracks

`HlsRequest.addTracks(source, package, HlsContent.AUDIO | SUBTITLES)` encodes only the new tracks, beside
the existing ones, and merges them into `master.m3u8` in place.

- **The existing master is read by a strict parser.** A tag it does not model is refused, never dropped.
- **The merge is safe under concurrency.** It runs under an in-JVM lock and an OS file lock
  (`.master.m3u8.lock`), and the result is written atomically. Concurrent additions keep each other's
  tracks.
- **A rerun replaces its own rendition** instead of adding a second one.

### Encryption

`HlsEncryption.aes128(keyStore)` encrypts the package with one random 16-byte key.

- **The key is written at run time,** to `<keyStore>/<kid>.key`, and only if that file does not exist yet.
  Reruns therefore stay decryptable.
- **The key is never exposed.** It reaches FFmpeg through `-hls_key_info_file`, never on the command line,
  and it is never in a plan, a payload or a log line.
- **Playlists reference it as `metopsis-key:<kid>`.** Your key server rewrites that URI.
- **Added audio reuses the package's key.** WebVTT subtitles stay unencrypted.

:::caution Windows
On Windows, a file that another process holds open (an editor, an antivirus scan, a player) cannot be
replaced. Writing `master.m3u8` then fails with "cannot write …master.m3u8". Close that program and run the
job again.
:::
