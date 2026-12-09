package com.metopsis.server.api;

import com.metopsis.server.api.view.JobEventView;
import com.metopsis.server.api.view.Nullable;
import io.swagger.v3.core.converter.ModelConverters;
import io.swagger.v3.oas.models.Components;
import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.info.Info;
import io.swagger.v3.oas.models.media.JsonSchema;
import io.swagger.v3.oas.models.media.Schema;
import java.lang.reflect.RecordComponent;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import org.springdoc.core.customizers.OpenApiCustomizer;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/** Document metadata for {@code /v3/api-docs}; the paths and schemas come from the controllers. */
@Configuration(proxyBeanMethods = false)
public class OpenApiConfiguration {

  private static final String API_PACKAGE = JobEventView.class.getPackageName();

  public OpenApiConfiguration() {}

  @Bean
  public OpenAPI metopsisOpenApi() {
    String version = Objects.requireNonNullElse(OpenApiConfiguration.class.getPackage().getImplementationVersion(), "dev");
    return new OpenAPI()
        .info(new Info()
            .title("Metopsis API")
            .version(version)
            .description("Submit and follow FFmpeg jobs. Live updates: GET /api/events (server-sent events "
                + "whose data is a JobEventView)."));
  }

  /**
   * Two corrections springdoc cannot make by itself:
   *
   * <ul>
   *   <li>the event stream returns an emitter, so {@link JobEventView} is added explicitly;
   *   <li>the API records are always serialized whole, so every component is {@code required},
   *       and those marked {@link Nullable} may be null. Without this, generated clients would
   *       see every field as optional.
   * </ul>
   */
  @Bean
  public OpenApiCustomizer apiRecordSchemas() {
    return api -> {
      if (api.getComponents() == null) {
        api.setComponents(new Components());
      }
      ModelConverters.getInstance().readAll(JobEventView.class).forEach(api.getComponents()::addSchemas);
      api.getComponents().getSchemas().forEach((name, schema) -> apiRecord(name).ifPresent(type -> describe(type, schema)));
    };
  }

  private static Optional<Class<?>> apiRecord(String schemaName) {
    try {
      Class<?> type = Class.forName(API_PACKAGE + "." + schemaName);
      return type.isRecord() ? Optional.of(type) : Optional.empty();
    } catch (ClassNotFoundException e) {
      return Optional.empty();
    }
  }

  @SuppressWarnings({"rawtypes", "unchecked"})
  private static void describe(Class<?> type, Schema schema) {
    Map<String, Schema> properties = schema.getProperties();
    if (properties == null) {
      return;
    }
    List<String> required = new ArrayList<>();
    for (RecordComponent component : type.getRecordComponents()) {
      Schema property = properties.get(component.getName());
      if (property == null) {
        continue;
      }
      required.add(component.getName());
      if (component.isAnnotationPresent(Nullable.class)) {
        properties.put(component.getName(), nullable(property));
      }
    }
    schema.setRequired(required);
  }

  /** OpenAPI 3.1: a type list with "null", or for a reference, one of the reference and null. */
  @SuppressWarnings({"rawtypes", "unchecked"})
  private static Schema nullable(Schema property) {
    if (property.get$ref() != null) {
      // JsonSchema: a plain Schema holding only a type is written as `true` in 3.1 mode
      return new JsonSchema().oneOf(List.of(new JsonSchema().$ref(property.get$ref()), new JsonSchema().typesItem("null")));
    }
    property.addType("null");
    return property;
  }
}
