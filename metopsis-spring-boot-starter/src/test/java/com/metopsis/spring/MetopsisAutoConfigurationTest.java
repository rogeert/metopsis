package com.metopsis.spring;

import static org.assertj.core.api.Assertions.assertThat;

import com.metopsis.core.FFmpeg;
import com.metopsis.core.FFmpegUnavailableException;
import com.metopsis.engine.EngineSettings;
import com.metopsis.engine.JobEngine;
import java.nio.file.Path;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.env.StandardEnvironment;

/** Which beans there are, and what the settings do. */
class MetopsisAutoConfigurationTest {

    @TempDir
    private Path empty;

    private final ApplicationContextRunner application =
            new ApplicationContextRunner().withConfiguration(AutoConfigurations.of(MetopsisAutoConfiguration.class));

    @Test
    void addsNothingIfItIsSwitchedOff() {
        application.withPropertyValues("metopsis.enabled=false", "metopsis.ffmpeg.home=" + empty)
                .run(context -> assertThat(context).hasNotFailed()
                        .doesNotHaveBean(FFmpeg.class)
                        .doesNotHaveBean(JobEngine.class)
                        .doesNotHaveBean(JobEngineLifecycle.class)
                        .doesNotHaveBean(MetopsisProperties.class));
    }

    @Test
    void doesNotStartWithoutFFmpeg() {
        application.withPropertyValues("metopsis.ffmpeg.home=" + empty)
                .run(context -> assertThat(context).getFailure().rootCause()
                        .isInstanceOf(FFmpegUnavailableException.class).hasMessageContaining(empty.toString()));
    }

    /** Without the variables of this computer, because METOPSIS_FFMPEG_HOME sets a property too. */
    @Test
    void hasTheDefaultsOfTheEngine() {
        new ApplicationContextRunner().withUserConfiguration(OnlyProperties.class).withInitializer(context -> context
                .getEnvironment().getPropertySources()
                .remove(StandardEnvironment.SYSTEM_ENVIRONMENT_PROPERTY_SOURCE_NAME)).run(context -> {
            MetopsisProperties properties = context.getBean(MetopsisProperties.class);
            assertThat(properties.enabled()).isTrue();
            assertThat(properties.ffmpeg().home()).isNull();
            assertThat(properties.engine().maxRunning()).isEqualTo(EngineSettings.defaults().maxRunning());
            assertThat(properties.engine().maxOnGraphicsCard()).isNull();
            assertThat(EngineSettings.defaults().maxOnGraphicsCard()).isEmpty();
            assertThat(properties.engine().keptFinished()).isEqualTo(EngineSettings.defaults().keptFinished());
        });
    }

    @Nested
    class WithFFmpeg {

        @BeforeEach
        void requireFFmpeg() {
            InstalledFFmpeg.require();
        }

        @Test
        void addsFFmpegAndAnEngine() {
            application.run(context -> assertThat(context)
                    .hasSingleBean(FFmpeg.class)
                    .hasSingleBean(JobEngine.class)
                    .hasSingleBean(JobEngineLifecycle.class));
        }

        /** As an environment variable without a value gives it. */
        @Test
        void ignoresAnEmptyHome() {
            application.withPropertyValues("metopsis.ffmpeg.home=").run(context -> assertThat(context).hasNotFailed());
        }

        /** The wrong home proves that no other FFmpeg is looked for. */
        @Test
        void usesTheFFmpegOfTheApplication() {
            application.withUserConfiguration(OwnFFmpeg.class).withPropertyValues("metopsis.ffmpeg.home=" + empty)
                    .run(context -> assertThat(context).hasNotFailed()
                            .hasSingleBean(JobEngine.class).getBean(FFmpeg.class).isSameAs(context.getBean("mine")));
        }

        @Test
        void usesTheEngineOfTheApplication() {
            application.withUserConfiguration(OwnEngine.class)
                    .run(context -> assertThat(context).hasSingleBean(JobEngineLifecycle.class)
                            .getBean(JobEngine.class).isSameAs(context.getBean("mine")));
        }

        @Test
        void leavesSeveralEnginesAlone() {
            application.withUserConfiguration(OwnEngine.class, SecondEngine.class)
                    .run(context -> assertThat(context).hasNotFailed().doesNotHaveBean(JobEngineLifecycle.class));
        }

        @ParameterizedTest
        @CsvSource({
            "metopsis.engine.max-running,   0,  At least 1 job",
            "metopsis.engine.max-on-graphics-card, 0, At least 1 job",
            "metopsis.engine.kept-finished, -1, must not be negative"
        })
        void namesAWrongSetting(String property, String value, String reason) {
            application.withPropertyValues(property + "=" + value)
                    .run(context -> assertThat(context).getFailure().rootCause()
                            .hasMessageContaining(property).hasMessageContaining(value).hasMessageContaining(reason));
        }
    }

    @Configuration(proxyBeanMethods = false)
    @EnableConfigurationProperties(MetopsisProperties.class)
    static class OnlyProperties {}

    @Configuration(proxyBeanMethods = false)
    static class OwnFFmpeg {

        @Bean
        FFmpeg mine() {
            return FFmpeg.find();
        }
    }

    @Configuration(proxyBeanMethods = false)
    static class OwnEngine {

        @Bean
        JobEngine mine(FFmpeg ffmpeg) {
            return JobEngine.create(ffmpeg);
        }
    }

    @Configuration(proxyBeanMethods = false)
    static class SecondEngine {

        @Bean
        JobEngine another(FFmpeg ffmpeg) {
            return JobEngine.create(ffmpeg);
        }
    }
}
