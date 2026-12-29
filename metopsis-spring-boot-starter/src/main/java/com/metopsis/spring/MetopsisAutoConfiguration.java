package com.metopsis.spring;

import com.metopsis.core.FFmpeg;
import com.metopsis.engine.EngineSettings;
import com.metopsis.engine.JobEngine;
import com.metopsis.engine.JobListener;
import java.nio.file.Path;
import java.util.function.IntFunction;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBooleanProperty;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnSingleCandidate;
import org.springframework.boot.autoconfigure.condition.SearchStrategy;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.context.properties.source.InvalidConfigurationPropertyValueException;
import org.springframework.context.ApplicationContext;
import org.springframework.context.annotation.Bean;

/**
 * Adds an {@link FFmpeg} and a {@link JobEngine} to the application, each only if it has none of its own.
 *
 * <p>From the start of the application, the engine tells every {@link JobListener} bean about its jobs. At the end, it
 * stops them before other beans are destroyed. That is also so for an engine of the application's own, unless there are
 * several.
 */
@AutoConfiguration
@ConditionalOnBooleanProperty(
        prefix = MetopsisProperties.PREFIX, name = MetopsisProperties.ENABLED, matchIfMissing = true)
@EnableConfigurationProperties(MetopsisProperties.class)
public final class MetopsisAutoConfiguration {

    static final String FFMPEG_BEAN = "metopsisFFmpeg";

    MetopsisAutoConfiguration() {}

    @Bean(FFMPEG_BEAN)
    @ConditionalOnMissingBean
    FFmpeg metopsisFFmpeg(MetopsisProperties properties) {
        Path home = properties.ffmpeg().home();
        return home == null || home.toString().isBlank() ? FFmpeg.find() : FFmpeg.in(home);
    }

    @Bean
    @ConditionalOnMissingBean
    JobEngine metopsisJobEngine(FFmpeg ffmpeg, MetopsisProperties properties) {
        MetopsisProperties.Engine wanted = properties.engine();
        EngineSettings settings = checked(
                MetopsisProperties.MAX_RUNNING, wanted.maxRunning(), EngineSettings.defaults()::withMaxRunning);
        settings = checked(MetopsisProperties.KEPT_FINISHED, wanted.keptFinished(), settings::withKeptFinished);
        if (wanted.maxOnGraphicsCard() != null) {
            settings = checked(MetopsisProperties.MAX_ON_GRAPHICS_CARD, wanted.maxOnGraphicsCard(),
                    settings::withMaxOnGraphicsCard);
        }
        return JobEngine.create(ffmpeg, settings);
    }

    /** Only for an engine of this context: that of a parent goes on when this one is closed. */
    @Bean
    @ConditionalOnSingleCandidate(value = JobEngine.class, search = SearchStrategy.CURRENT)
    JobEngineLifecycle metopsisJobEngineLifecycle(
            JobEngine engine, ObjectProvider<JobListener> listeners, ApplicationContext context) {
        return new JobEngineLifecycle(engine, listeners, context);
    }

    /** The engine knows its limits, and Spring Boot shows where a wrong value was set. */
    private static EngineSettings checked(String property, int value, IntFunction<EngineSettings> setting) {
        try {
            return setting.apply(value);
        } catch (IllegalArgumentException e) {
            throw new InvalidConfigurationPropertyValueException(property, value, e.getMessage());
        }
    }
}
