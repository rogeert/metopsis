package com.metopsis.spring;

import com.metopsis.engine.JobEngine;
import io.micrometer.core.instrument.binder.MeterBinder;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnClass;
import org.springframework.boot.autoconfigure.condition.ConditionalOnSingleCandidate;
import org.springframework.boot.autoconfigure.condition.SearchStrategy;
import org.springframework.context.annotation.Bean;

/** Adds numbers about the jobs to the metrics of an application that has some. */
@AutoConfiguration(after = MetopsisAutoConfiguration.class)
@ConditionalOnClass(MeterBinder.class)
final class MetopsisMetricsAutoConfiguration {

    @Bean
    @ConditionalOnSingleCandidate(value = JobEngine.class, search = SearchStrategy.CURRENT)
    JobMetrics metopsisJobMetrics(JobEngine engine) {
        return new JobMetrics(engine);
    }
}
