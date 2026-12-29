package com.metopsis.spring;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.entry;

import com.metopsis.core.FFmpeg;
import com.metopsis.core.FFmpegCommand;
import com.metopsis.engine.Job;
import com.metopsis.engine.JobEngine;
import io.micrometer.core.instrument.Meter;
import io.micrometer.core.instrument.MeterRegistry;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.TimeUnit;
import java.util.function.DoubleSupplier;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.health.autoconfigure.contributor.HealthContributorAutoConfiguration;
import org.springframework.boot.health.autoconfigure.registry.HealthContributorRegistryAutoConfiguration;
import org.springframework.boot.health.contributor.Health;
import org.springframework.boot.health.contributor.HealthIndicator;
import org.springframework.boot.health.contributor.Status;
import org.springframework.boot.health.registry.HealthContributorRegistry;
import org.springframework.boot.micrometer.metrics.autoconfigure.MetricsAutoConfiguration;
import org.springframework.boot.micrometer.metrics.autoconfigure.export.simple.SimpleMetricsExportAutoConfiguration;
import org.springframework.boot.test.context.FilteredClassLoader;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

/** What an application with Spring Boot Actuator shows about the jobs. */
@Timeout(60)
class MonitoringTest {

    @TempDir
    private Path folder;

    private final ApplicationContextRunner application = new ApplicationContextRunner().withConfiguration(
            AutoConfigurations.of(MetopsisAutoConfiguration.class, MetopsisHealthAutoConfiguration.class,
                    MetopsisMetricsAutoConfiguration.class, HealthContributorAutoConfiguration.class,
                    HealthContributorRegistryAutoConfiguration.class, MetricsAutoConfiguration.class,
                    SimpleMetricsExportAutoConfiguration.class));

    @BeforeAll
    static void requireFFmpeg() {
        InstalledFFmpeg.require();
    }

    @Test
    void isHealthyUntilTheEngineIsClosed() {
        application.run(context -> {
            JobEngine engine = context.getBean(JobEngine.class);
            HealthIndicator indicator = (HealthIndicator) context.getBean(HealthContributorRegistry.class)
                    .getContributor("metopsis");
            Job slow = engine.submit("slow", InstalledFFmpeg.slow(folder.resolve("slow.mpg")));

            Health health = indicator.health();

            assertThat(health.getStatus()).isEqualTo(Status.UP);
            assertThat(health.getDetails()).contains(entry("version", context.getBean(FFmpeg.class).version()));
            assertThat((long) health.getDetails().get("queued") + (long) health.getDetails().get("running")).isOne();
            slow.stop();
            slow.await();
            engine.close();
            assertThat(indicator.health().getStatus()).isEqualTo(Status.DOWN);
        });
    }

    @Test
    void leavesTheHealthOutIfAsked() {
        application.withPropertyValues("management.health.metopsis.enabled=false")
                .run(context -> assertThat(context).hasNotFailed().doesNotHaveBean("metopsisHealthIndicator"));
    }

    @Test
    void countsJobs() {
        application.run(context -> {
            JobEngine engine = context.getBean(JobEngine.class);
            MeterRegistry meters = context.getBean(MeterRegistry.class);
            assertThat(finished(meters, "failed")).isZero();

            engine.submit("quick", InstalledFFmpeg.quick(folder.resolve("quick.mpg"))).await();
            engine.submit("broken", FFmpegCommand.raw("-i", folder.resolve("missing").toString(), "-f", "null", "-"))
                    .await();
            Job slow = engine.submit("slow", InstalledFFmpeg.slow(folder.resolve("slow.mpg")));
            // Listeners hear of a change a moment after it.
            awaitOne(() -> finished(meters, "completed"));
            awaitOne(() -> finished(meters, "failed"));
            awaitOne(() -> meters.get("metopsis.jobs").tag("state", "running").gauge().value());

            assertThat(meters.get("metopsis.jobs").tag("state", "queued").gauge().value()).isZero();
            assertThat(meters.get("metopsis.jobs.duration").tag("state", "completed").timer().max(
                    TimeUnit.NANOSECONDS)).isBetween(1.0, (double) Duration.ofMinutes(1).toNanos());
            assertThat(meters.getMeters()).filteredOn(meter -> meter.getId().getName().startsWith("metopsis"))
                    .extracting(Meter::getId).allSatisfy(id -> assertThat(id.getTags()).hasSize(1));
            slow.stop();
        });
    }

    private static void awaitOne(DoubleSupplier number) throws InterruptedException {
        while (number.getAsDouble() != 1) {
            Thread.sleep(20);
        }
    }

    private static double finished(MeterRegistry meters, String state) {
        return meters.get("metopsis.jobs.finished").tag("state", state).counter().count();
    }

    /** Most applications have both or none, and the starter brings neither. */
    @Test
    void worksWithoutTheirLibraries() {
        for (List<String> missing : List.of(List.of("org.springframework.boot.health"), List.of("io.micrometer"),
                List.of("org.springframework.boot.health", "io.micrometer"))) {
            new ApplicationContextRunner()
                    .withConfiguration(AutoConfigurations.of(MetopsisAutoConfiguration.class,
                            MetopsisHealthAutoConfiguration.class, MetopsisMetricsAutoConfiguration.class))
                    .withClassLoader(new FilteredClassLoader(missing.toArray(String[]::new)))
                    .run(context -> {
                        assertThat(context).hasNotFailed().hasSingleBean(JobEngine.class);
                        assertThat(context.containsBean("metopsisHealthIndicator"))
                                .isEqualTo(!missing.contains("org.springframework.boot.health"));
                        assertThat(context.containsBean("metopsisJobMetrics"))
                                .isEqualTo(!missing.contains("io.micrometer"));
                    });
        }
    }
}
