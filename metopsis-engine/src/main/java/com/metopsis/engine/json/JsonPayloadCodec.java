package com.metopsis.engine.json;

import com.metopsis.core.hls.MasterUpdate;
import com.metopsis.core.hls.Rendition;
import com.metopsis.engine.task.EncryptSegmentsTask;
import com.metopsis.engine.task.FFmpegTask;
import com.metopsis.engine.task.TaskPayload;
import com.metopsis.engine.task.UpdateMasterTask;
import com.metopsis.engine.task.WriteFileTask;
import com.metopsis.engine.task.WriteKeyTask;
import com.metopsis.engine.task.WriteMasterTask;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Function;

/**
 * JSON payload codec. Built-in payloads ({@link FFmpegTask}, {@link WriteFileTask}, {@link
 * WriteMasterTask}, {@link UpdateMasterTask}, {@link WriteKeyTask}, {@link EncryptSegmentsTask})
 * are registered;
 * applications add theirs with {@link #register}:
 *
 * <pre>{@code
 * codec.register("transcribe", Transcribe.class,
 *     t -> Map.of("input", t.input().toString(), "language", t.language()),
 *     m -> new Transcribe(Path.of((String) m.get("input")), (String) m.get("language")));
 * }</pre>
 *
 * Documents are read with SnakeYAML Engine's JSON schema (JSON is a subset of YAML 1.2) and written
 * by {@link JsonWriter}.
 */
public final class JsonPayloadCodec implements PayloadCodec {

  private record Binding<P extends TaskPayload>(
      String type, Class<P> payloadClass, Function<P, Map<String, Object>> encoder, Function<Map<String, Object>, P> decoder) {

    Map<String, Object> encode(TaskPayload payload) {
      return encoder.apply(payloadClass.cast(payload));
    }
  }

  private final Map<String, Binding<?>> byType = new ConcurrentHashMap<>();
  private final Map<Class<?>, Binding<?>> byClass = new ConcurrentHashMap<>();

  private JsonPayloadCodec() {}

  public static JsonPayloadCodec withBuiltIns() {
    return new JsonPayloadCodec()
        .register(FFmpegTask.TYPE, FFmpegTask.class, JsonPayloadCodec::encodeFfmpeg, JsonPayloadCodec::decodeFfmpeg)
        .register(WriteFileTask.TYPE, WriteFileTask.class,
            w -> ordered("path", w.path().toString(), "content", w.content()),
            m -> new WriteFileTask(Path.of(string(m, "path")), string(m, "content")))
        .register(WriteMasterTask.TYPE, WriteMasterTask.class,
            w -> ordered("master", w.master().toString(), "content", w.content()),
            m -> new WriteMasterTask(Path.of(string(m, "master")), string(m, "content")))
        .register(UpdateMasterTask.TYPE, UpdateMasterTask.class, JsonPayloadCodec::encodeUpdateMaster, JsonPayloadCodec::decodeUpdateMaster)
        .register(WriteKeyTask.TYPE, WriteKeyTask.class,
            k -> ordered("kid", k.kid().toString(), "keyStore", k.keyStore().toString(), "existing", k.existing()),
            m -> new WriteKeyTask(UUID.fromString(string(m, "kid")), Path.of(string(m, "keyStore")), Boolean.TRUE.equals(m.get("existing"))))
        .register(EncryptSegmentsTask.TYPE, EncryptSegmentsTask.class,
            e -> ordered("kid", e.kid().toString(), "keyStore", e.keyStore().toString(),
                "directories", e.directories().stream().map(Path::toString).toList()),
            m -> new EncryptSegmentsTask(
                UUID.fromString(string(m, "kid")), Path.of(string(m, "keyStore")), strings(m, "directories").stream().map(Path::of).toList()));
  }

  public <P extends TaskPayload> JsonPayloadCodec register(
      String type, Class<P> payloadClass, Function<P, Map<String, Object>> encoder, Function<Map<String, Object>, P> decoder) {
    Binding<P> binding = new Binding<>(type, payloadClass, encoder, decoder);
    if (byType.putIfAbsent(type, binding) != null) {
      throw new IllegalArgumentException("Payload type '" + type + "' is already registered");
    }
    byClass.put(payloadClass, binding);
    return this;
  }

  @Override
  public EncodedPayload encode(TaskPayload payload) {
    Binding<?> binding = byClass.get(payload.getClass());
    if (binding == null) {
      throw new IllegalArgumentException("No codec for payload " + payload.getClass().getName());
    }
    return new EncodedPayload(binding.type(), JsonWriter.write(binding.encode(payload)));
  }

  @Override
  public TaskPayload decode(EncodedPayload encoded) {
    Binding<?> binding = byType.get(encoded.type());
    if (binding == null) {
      throw new IllegalArgumentException("Unknown payload type '" + encoded.type() + "'");
    }
    Map<String, Object> map;
    try {
      map = JsonReader.readObject(encoded.json());
    } catch (IllegalArgumentException e) {
      throw new IllegalArgumentException("Malformed payload JSON: " + e.getMessage(), e);
    }
    try {
      return binding.decoder().apply(map);
    } catch (ClassCastException | NullPointerException e) {
      throw new IllegalArgumentException("Payload '" + encoded.type() + "' has unexpected fields: " + e.getMessage(), e);
    }
  }

  // ---- built-ins -------------------------------------------------------------------------------

  private static Map<String, Object> encodeFfmpeg(FFmpegTask t) {
    Map<String, Object> m = new LinkedHashMap<>();
    m.put("arguments", t.arguments());
    m.put("directories", t.directories().stream().map(Path::toString).toList());
    m.put("mediaDurationMillis", t.mediaDuration().map(Duration::toMillis).orElse(null));
    m.put("workingDirectory", t.workingDirectory().map(Path::toString).orElse(null));
    return m;
  }

  private static FFmpegTask decodeFfmpeg(Map<String, Object> m) {
    return new FFmpegTask(
        strings(m, "arguments"),
        strings(m, "directories").stream().map(Path::of).toList(),
        Optional.ofNullable(m.get("mediaDurationMillis")).map(v -> Duration.ofMillis(((Number) v).longValue())),
        // absent in payloads stored before the field existed
        Optional.ofNullable((String) m.get("workingDirectory")).map(Path::of));
  }

  private static Map<String, Object> encodeUpdateMaster(UpdateMasterTask t) {
    List<Map<String, Object>> updates = new ArrayList<>();
    for (MasterUpdate u : t.updates()) {
      Rendition r = u.rendition();
      Map<String, Object> m = new LinkedHashMap<>();
      m.put("type", r.type().name());
      m.put("groupId", r.groupId());
      m.put("name", r.name());
      m.put("language", r.language().orElse(null));
      m.put("default", r.isDefault());
      m.put("autoselect", r.autoselect());
      m.put("forced", r.forced());
      m.put("channels", r.channels().isPresent() ? r.channels().getAsInt() : null);
      m.put("uri", r.uri());
      m.put("codecs", u.codecs());
      m.put("bandwidth", u.bandwidth());
      m.put("minVersion", u.minVersion());
      updates.add(m);
    }
    return ordered("master", t.master().toString(), "updates", updates);
  }

  private static UpdateMasterTask decodeUpdateMaster(Map<String, Object> m) {
    Object raw = m.get("updates");
    if (!(raw instanceof List<?> list)) {
      throw new IllegalArgumentException("'updates' must be an array");
    }
    List<MasterUpdate> updates = new ArrayList<>();
    for (Object item : list) {
      if (!(item instanceof Map<?, ?> u)) {
        throw new IllegalArgumentException("'updates' must hold objects");
      }
      Map<String, Object> f = new LinkedHashMap<>();
      u.forEach((k, v) -> f.put(String.valueOf(k), v));
      Rendition rendition =
          new Rendition(
              Rendition.Type.valueOf(string(f, "type")),
              string(f, "groupId"),
              string(f, "name"),
              Optional.ofNullable((String) f.get("language")),
              (Boolean) f.get("default"),
              (Boolean) f.get("autoselect"),
              (Boolean) f.get("forced"),
              f.get("channels") == null ? OptionalInt.empty() : OptionalInt.of(((Number) f.get("channels")).intValue()),
              string(f, "uri"));
      updates.add(
          new MasterUpdate(rendition, strings(f, "codecs"), ((Number) f.get("bandwidth")).longValue(), ((Number) f.get("minVersion")).intValue()));
    }
    return new UpdateMasterTask(Path.of(string(m, "master")), updates);
  }

  private static Map<String, Object> ordered(Object... keyValues) {
    Map<String, Object> m = new LinkedHashMap<>();
    for (int i = 0; i < keyValues.length; i += 2) {
      m.put((String) keyValues[i], keyValues[i + 1]);
    }
    return m;
  }

  private static String string(Map<String, Object> m, String key) {
    Object v = m.get(key);
    if (!(v instanceof String s)) {
      throw new IllegalArgumentException("'" + key + "' must be a string");
    }
    return s;
  }

  private static List<String> strings(Map<String, Object> m, String key) {
    Object v = m.get(key);
    if (v == null) {
      return List.of();
    }
    if (!(v instanceof List<?> list)) {
      throw new IllegalArgumentException("'" + key + "' must be an array");
    }
    return list.stream().map(String::valueOf).toList();
  }
}
