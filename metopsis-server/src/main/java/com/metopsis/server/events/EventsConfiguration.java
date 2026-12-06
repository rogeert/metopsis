package com.metopsis.server.events;

import com.metopsis.jobs.JobEngine;
import com.metopsis.server.MetopsisServerProperties;
import com.metopsis.server.api.JobViews;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration(proxyBeanMethods = false)
public class EventsConfiguration {

  public EventsConfiguration() {}

  /** Closed before the engine (it depends on it), which ends every open stream at shutdown. */
  @Bean(destroyMethod = "close")
  public JobEventHub jobEventHub(JobEngine engine, JobViews views, MetopsisServerProperties properties) {
    JobEventHub hub = new JobEventHub(views, properties.events().bufferSize(), properties.events().subscriberQueue());
    engine.addListener(hub::publish);
    return hub;
  }
}
