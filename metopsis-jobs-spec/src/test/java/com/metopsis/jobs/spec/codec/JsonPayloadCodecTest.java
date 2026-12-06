package com.metopsis.jobs.spec.codec;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.metopsis.jobs.task.FFmpegTask;
import com.metopsis.jobs.task.TaskPayload;
import com.metopsis.jobs.task.WriteFileTask;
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

    // payloads stored before workingDirectory existed still decode
    assertEquals(
        new FFmpegTask(List.of("-version"), List.of(), Optional.empty()),
        codec.decode(new EncodedPayload("ffmpeg", "{\"arguments\":[\"-version\"],\"directories\":[]}")));

    FFmpegTask noDuration = new FFmpegTask(List.of("-version"), List.of(), Optional.empty());
    assertEquals(noDuration, codec.decode(codec.encode(noDuration)));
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
    try (InputStream in = getClass().getResourceAsStream("/com/metopsis/jobs/spec/metopsis-v1.schema.json")) {
      String text = new String(in.readAllBytes(), StandardCharsets.UTF_8);
      Object schema = new Load(LoadSettings.builder().build()).loadFromString(text);
      assertTrue(schema instanceof Map<?, ?>);
      for (String type : List.of("\"const\": \"ffmpeg\"", "\"const\": \"hls\"", "\"const\": \"thumbnails\"")) {
        assertTrue(text.contains(type), type);
      }
    }
  }
}
