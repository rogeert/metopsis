package com.metopsis.spring;

import static com.metopsis.engine.JobState.CANCELLED;
import static com.metopsis.engine.JobState.COMPLETED;
import static com.metopsis.engine.JobState.QUEUED;
import static com.metopsis.engine.JobState.RUNNING;
import static com.metopsis.engine.JobState.STOPPED;
import static com.metopsis.engine.JobState.STOPPING;
import static org.assertj.core.api.Assertions.assertThat;

import com.metopsis.engine.Job;
import com.metopsis.engine.JobEngine;
import com.metopsis.engine.JobListener;
import com.metopsis.spring.Recorder.Store;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Set;
import java.util.stream.Collectors;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.ApplicationContext;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.context.SmartLifecycle;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/** What happens to jobs and listeners when an application starts, stops and ends. */
@Timeout(60)
class JobEngineLifecycleTest {

    /** Where the web server of Spring Boot starts and stops. */
    private static final int WEB_SERVER_PHASE = SmartLifecycle.DEFAULT_PHASE - 2048;

    /** Where thread pools of Spring stop. */
    private static final int THREAD_POOL_PHASE = Integer.MAX_VALUE / 2;

    @TempDir
    private Path folder;

    private final Set<ProcessHandle> before = ProcessHandle.current().descendants().collect(Collectors.toSet());

    private final ApplicationContextRunner application = new ApplicationContextRunner()
            .withConfiguration(AutoConfigurations.of(MetopsisAutoConfiguration.class))
            .withUserConfiguration(Recorder.Beans.class);

    @BeforeAll
    static void requireFFmpeg() {
        InstalledFFmpeg.require();
    }

    /** Only looks; a test never ends a process. */
    @AfterEach
    void nothingIsLeft() {
        assertThat(ProcessHandle.current().descendants().filter(process -> !before.contains(process))
                .filter(process -> process.info().command().orElse("").contains("ffmpeg"))).isEmpty();
    }

    @Test
    void tellsListenerBeansAboutAJob() {
        application.run(context -> {
            submitQuick(context).await();
            Store store = context.getBean(Store.class);
            store.await(COMPLETED);

            assertThat(store.states()).containsExactly(QUEUED, RUNNING, COMPLETED);
        });
    }

    /** Fails if the engine is only closed as a bean: its listeners go first then, and their store too. */
    @Test
    void endsJobsWhileListenersCanStillUseOtherBeans() {
        application.run(context -> {
            Store store = context.getBean(Store.class);
            awaitWriting(submitSlow(context));

            context.getSourceApplicationContext().close();

            assertThat(store.states()).containsExactly(QUEUED, RUNNING, STOPPING, STOPPED);
        });
    }

    @Test
    void alsoServesAnEngineOfTheApplication() {
        application.withUserConfiguration(MetopsisAutoConfigurationTest.OwnEngine.class).run(context -> {
            submitQuick(context).await();
            context.getBean(Store.class).await(COMPLETED);
        });
    }

    /** Such an application may be older than its use of the starter. */
    @Test
    void acceptsListenersThatAreAlreadyConnected() {
        application.withUserConfiguration(ConnectsByItself.class).run(context -> {
            submitQuick(context).await();
            Store store = context.getBean(Store.class);
            store.await(COMPLETED);

            assertThat(store.states()).containsExactly(QUEUED, RUNNING, COMPLETED);
        });
    }

    @Test
    void takesJobsAgainAfterAStopAndAStart() {
        application.run(context -> {
            ConfigurableApplicationContext source = context.getSourceApplicationContext();
            Store store = context.getBean(Store.class);
            Job slow = submitSlow(context);
            awaitWriting(slow);

            source.stop();
            assertThat(slow.await().state()).isEqualTo(STOPPED);
            source.start();
            submitQuick(context).await();
            store.await(COMPLETED);

            assertThat(store.states())
                    .containsExactly(QUEUED, RUNNING, STOPPING, STOPPED, QUEUED, RUNNING, COMPLETED);
        });
    }

    @Test
    void tellsTheLastChangesAlsoIfTheApplicationWasStoppedBefore() {
        application.run(context -> {
            ConfigurableApplicationContext source = context.getSourceApplicationContext();
            Store store = context.getBean(Store.class);
            source.stop();
            awaitWriting(submitSlow(context));

            source.close();

            assertThat(store.states()).endsWith(STOPPED);
        });
    }

    /** Spring's test support sets contexts aside that no test uses at the moment. */
    @Test
    void letsJobsGoOnDuringAPause() {
        application.run(context -> {
            ConfigurableApplicationContext source = context.getSourceApplicationContext();
            Job slow = submitSlow(context);
            context.getBean(Store.class).await(RUNNING);

            source.pause();
            source.restart();

            assertThat(slow.snapshot().state()).isEqualTo(RUNNING);
        });
    }

    @Test
    void leavesTheEngineOfAParentAlone() {
        application.run(parent -> {
            new ApplicationContextRunner().withParent(parent)
                    .withConfiguration(AutoConfigurations.of(MetopsisAutoConfiguration.class))
                    .run(child -> assertThat(child.getBean(JobEngine.class)).isSameAs(parent.getBean(JobEngine.class)));

            assertThat(submitQuick(parent).await().state()).isEqualTo(COMPLETED);
        });
    }

    @Test
    void leavesNothingBehindIfTheStartFails() {
        application.withUserConfiguration(FailsAfterAJob.class)
                .withBean("folder", Path.class, () -> folder)
                .run(context -> assertThat(context).hasFailed());

        assertThat(folder.resolve("slow.mpg")).exists();
    }

    @Test
    void runsAsManyJobsAtOnceAsSet() {
        application.withPropertyValues("metopsis.engine.max-running=1").run(context -> {
            submitSlow(context);
            Job second = context.getBean(JobEngine.class)
                    .submit("second", InstalledFFmpeg.slow(folder.resolve("second.mpg")));
            context.getBean(Store.class).await(RUNNING);

            assertThat(second.snapshot().state()).isEqualTo(QUEUED);
            second.stop();
            assertThat(second.await().state()).isEqualTo(CANCELLED);
        });
    }

    @Test
    void stopsAfterTheWebServerAndBeforeThreadPools() {
        assertThat(JobEngineLifecycle.PHASE).isLessThan(WEB_SERVER_PHASE).isGreaterThan(THREAD_POOL_PHASE);
    }

    /** An older FFmpeg that is stopped before that leaves no file, and the job counts as aborted. */
    private static void awaitWriting(Job job) throws InterruptedException {
        while (job.snapshot().progress().filter(progress -> progress.time().isPositive()).isEmpty()) {
            Thread.sleep(20);
        }
    }

    private Job submitQuick(ApplicationContext context) {
        return context.getBean(JobEngine.class).submit("quick", InstalledFFmpeg.quick(folder.resolve("quick.mpg")));
    }

    private Job submitSlow(ApplicationContext context) {
        return context.getBean(JobEngine.class).submit("slow", InstalledFFmpeg.slow(folder.resolve("slow.mpg")));
    }

    /** Adds a listener itself, and has it under a second name too. */
    @Configuration(proxyBeanMethods = false)
    static class ConnectsByItself {

        @Bean
        JobListener alias(Recorder recorder, JobEngine engine) {
            engine.addListener(recorder);
            return recorder;
        }
    }

    @Configuration(proxyBeanMethods = false)
    static class FailsAfterAJob {

        @Bean
        Object broken(JobEngine engine, Path folder) throws InterruptedException {
            Path target = folder.resolve("slow.mpg");
            engine.submit("slow", InstalledFFmpeg.slow(target));
            while (Files.notExists(target)) {
                Thread.sleep(20);
            }
            throw new IllegalStateException("This bean can't be made.");
        }
    }
}
