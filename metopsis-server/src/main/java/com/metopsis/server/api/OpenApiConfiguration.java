package com.metopsis.server.api;

import com.metopsis.api.JobEventView;
import io.swagger.v3.core.converter.ModelConverters;
import io.swagger.v3.oas.models.Components;
import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.info.Info;
import java.util.Objects;
import org.springdoc.core.customizers.OpenApiCustomizer;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/** Document metadata for {@code /v3/api-docs}; the paths and schemas come from the controllers. */
@Configuration(proxyBeanMethods = false)
public class OpenApiConfiguration {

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
   * The event stream returns an emitter, so springdoc cannot see {@link JobEventView}; it is added
   * explicitly because clients (the UI's generated types) need it.
   */
  @Bean
  public OpenApiCustomizer eventSchemas() {
    return api -> {
      if (api.getComponents() == null) {
        api.setComponents(new Components());
      }
      ModelConverters.getInstance().readAll(JobEventView.class).forEach(api.getComponents()::addSchemas);
    };
  }
}
