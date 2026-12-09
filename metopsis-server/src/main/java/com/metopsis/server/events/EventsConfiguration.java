package com.metopsis.server.events;

import com.metopsis.engine.JobEngine;
import com.metopsis.server.MetopsisServerProperties;
import com.metopsis.server.api.JobViews;
import org.springframework.context.ApplicationListener;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.event.ContextClosedEvent;

@Configuration(proxyBeanMethods = false)
public class EventsConfiguration {

  public EventsConfiguration() {}

  @Bean(destroyMethod = "close")
  public JobEventHub jobEventHub(JobEngine engine, JobViews views, MetopsisServerProperties properties) {
    JobEventHub hub = new JobEventHub(views, properties.events().bufferSize(), properties.events().subscriberQueue());
    engine.addListener(hub::publish);
    return hub;
  }

  /**
   * Ends every open stream as soon as shutdown starts. The destroy method alone runs too late: it
   * comes after the web server's graceful shutdown, which waits for in-flight requests, and an
   * open event stream is one, so shutdown would sit out the whole grace period. {@link
   * ContextClosedEvent} is published before that phase.
   */
  @Bean
  public ApplicationListener<ContextClosedEvent> closeEventStreamsOnShutdown(JobEventHub hub) {
    return _ -> hub.close();
  }
}
