package com.metopsis.server;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.ConfigurationPropertiesScan;

/** The Metopsis server: REST + SSE over a job engine. Configuration lives in application.yaml. */
@SpringBootApplication
@ConfigurationPropertiesScan
public class MetopsisServerApplication {

  public MetopsisServerApplication() {}

  public static void main(String[] args) {
    SpringApplication.run(MetopsisServerApplication.class, args);
  }
}
