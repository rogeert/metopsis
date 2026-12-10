package com.metopsis.engine.json;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.metopsis.core.hls.MasterUpdate;
import com.metopsis.core.hls.Rendition;
import com.metopsis.engine.task.FFmpegTask;
import com.metopsis.engine.task.TaskPayload;
import com.metopsis.engine.task.UpdateMasterTask;
import com.metopsis.engine.task.WriteFileTask;
import com.metopsis.engine.task.WriteMasterTask;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.snakeyaml.engine.v2.api.Load;
import org.snakeyaml.engine.v2.api.LoadSettings;

class JsonPayloadCodecTest {

  record Transcribe(Path input, String language) implements TaskPayload {
    @Override
    public String type() {
      return "transcribe";
    }
  }

  @Test
  void roundTripsBuiltInPayloads() {
    JsonPayloadCodec codec = JsonPayloadCodec.withBuiltIns();
    FFmpegTask ffmpeg =
        new FFmpegTask(List.of("-i", "/in/a b.mkv", "-metadata", "title=\"Quote\" \\ tab\t", "/out/x.mp4"),
            List.of(Path.of("/out")), Optional.of(Duration.ofMillis(5250)), Optional.of(Path.of("/batches")));
    EncodedPayload encoded = codec.encode(ffmpeg);
    assertEquals("ffmpeg", encoded.type());
    // Paths are stored in their native form ("\out" on Windows), JSON-escaped.
    String out = Path.of("/out").toString().replace("\\", "\\\\");
    String batches = Path.of("/batches").toString().replace("\\", "\\\\");
    assertEquals(
        "{\"arguments\":[\"-i\",\"/in/a b.mkv\",\"-metadata\",\"title=\\\"Quote\\\" \\\\ tab\\t\",\"/out/x.mp4\"],"
            + "\"directories\":[\"" + out + "\"],\"mediaDurationMillis\":5250,\"workingDirectory\":\"" + batches + "\"}",
        encoded.json());
    assertEquals(ffmpeg, codec.decode(encoded));

    WriteFileTask write = new WriteFileTask(Path.of("/out/master.m3u8"), "#EXTM3U\n#EXT-X-VERSION:7\nè ");
    assertEquals(write, codec.decode(codec.encode(write)));
    WriteMasterTask master = new WriteMasterTask(Path.of("/out/master.m3u8"), "#EXTM3U\n");
    assertEquals("write-master", codec.encode(master).type());
    assertEquals(master, codec.decode(codec.encode(master)));

    // payloads stored before workingDirectory existed still decode
    assertEquals(
        new FFmpegTask(List.of("-version"), List.of(), Optional.empty()),
        codec.decode(new EncodedPayload("ffmpeg", "{\"arguments\":[\"-version\"],\"directories\":[]}")));

    FFmpegTask noDuration = new FFmpegTask(List.of("-version"), List.of(), Optional.empty());
    assertEquals(noDuration, codec.decode(codec.encode(noDuration)));

    UpdateMasterTask update =
        new UpdateMasterTask(
            Path.of("/out/master.m3u8"),
            List.of(
                new MasterUpdate(
                    Rendition.audio("audio", "Italiano \"dub\"".replace("\"", "'"), Optional.of("it"), true, 6, "audio/it/playlist.m3u8"),
                    List.of("mp4a.40.2"), 128_000, 7),
                new MasterUpdate(
                    Rendition.subtitles("subs", "Italiano (forced)", Optional.empty(), false, true, "sub/it-forced/playlist.m3u8"),
                    List.of(), 0, 3)));
    EncodedPayload encodedUpdate = codec.encode(update);
    assertEquals("update-master", encodedUpdate.type());
    assertEquals(update, codec.decode(encodedUpdate));

    var key = new com.metopsis.engine.task.WriteKeyTask(java.util.UUID.randomUUID(), java.nio.file.Path.of("keys").toAbsolutePath(), true);
    assertEquals("write-key", codec.encode(key).type());
    assertEquals(key, codec.decode(codec.encode(key)));
    // stored before the field existed: a new key
    String withoutExisting = codec.encode(key).json().replaceAll(",?\\s*\"existing\"\\s*:\\s*true", "");
    assertEquals(
        new com.metopsis.engine.task.WriteKeyTask(key.kid(), key.keyStore(), false),
        codec.decode(new EncodedPayload("write-key", withoutExisting)), withoutExisting);
    var encrypt =
        new com.metopsis.engine.task.EncryptSegmentsTask(
            key.kid(), key.keyStore(), java.util.List.of(java.nio.file.Path.of("out/video/720p").toAbsolutePath()));
    assertEquals("encrypt-segments", codec.encode(encrypt).type());
    assertEquals(encrypt, codec.decode(codec.encode(encrypt)));
  }

  @Test
  void applicationsRegisterTheirPayloads() {
    JsonPayloadCodec codec =
        JsonPayloadCodec.withBuiltIns()
            .register("transcribe", Transcribe.class,
                t -> Map.of("input", t.input().toString(), "language", t.language()),
                m -> new Transcribe(Path.of((String) m.get("input")), (String) m.get("language")));
    Transcribe t = new Transcribe(Path.of("/in/a.wav"), "it");
    assertEquals(t, codec.decode(codec.encode(t)));
    assertThrows(IllegalArgumentException.class, () -> codec.register("transcribe", Transcribe.class, x -> Map.of(), m -> t));
  }

  @Test
  void rejectsUnknownOrMalformedPayloads() {
    JsonPayloadCodec codec = JsonPayloadCodec.withBuiltIns();
    assertThrows(IllegalArgumentException.class, () -> codec.decode(new EncodedPayload("nope", "{}")));
    assertThrows(IllegalArgumentException.class, () -> codec.decode(new EncodedPayload("ffmpeg", "[1,2]")));
    assertThrows(IllegalArgumentException.class, () -> codec.decode(new EncodedPayload("write-file", "{\"path\": 3}")));
    assertThrows(IllegalArgumentException.class, () -> codec.encode(new Transcribe(Path.of("x"), "it")));
  }

  @Test
  void bundledJsonSchemaIsValidJsonAndCoversEveryTaskType() throws IOException {
    {
      String text = com.metopsis.engine.jobfile.JobFile.jsonSchema();
      Object schema = new Load(LoadSettings.builder().build()).loadFromString(text);
      assertTrue(schema instanceof Map<?, ?>);
      for (String type : List.of("ffmpeg", "hls", "hls-audio", "hls-subtitles", "thumbnails").stream().map(t -> "\"const\": \"" + t + "\"").toList()) {
        assertTrue(text.contains(type), type);
      }
    }
  }
}
