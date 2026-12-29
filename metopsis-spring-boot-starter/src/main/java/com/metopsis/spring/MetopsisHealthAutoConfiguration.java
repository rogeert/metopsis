package com.metopsis.spring;

import com.metopsis.core.FFmpeg;
import com.metopsis.engine.JobEngine;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnClass;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnSingleCandidate;
import org.springframework.boot.autoconfigure.condition.SearchStrategy;
import org.springframework.boot.health.autoconfigure.contributor.ConditionalOnEnabledHealthIndicator;
import org.springframework.boot.health.contributor.HealthIndicator;
import org.springframework.context.annotation.Bean;

/** Adds the job engine to the health of an application that shows its health. */
@AutoConfiguration(after = MetopsisAutoConfiguration.class)
@ConditionalOnClass({HealthIndicator.class, ConditionalOnEnabledHealthIndicator.class})
final class MetopsisHealthAutoConfiguration {

    static final String HEALTH_BEAN = "metopsisHealthIndicator";

    /** The switch is a condition here, not on the class: there, Spring would look for it even without its library. */
    @Bean(HEALTH_BEAN)
    @ConditionalOnEnabledHealthIndicator(MetopsisProperties.PREFIX)
    @ConditionalOnMissingBean(name = HEALTH_BEAN)
    @ConditionalOnSingleCandidate(value = JobEngine.class, search = SearchStrategy.CURRENT)
    JobEngineHealthIndicator metopsisHealthIndicator(JobEngine engine, ObjectProvider<FFmpeg> ffmpeg) {
        return new JobEngineHealthIndicator(engine, ffmpeg.getIfUnique());
    }
}
