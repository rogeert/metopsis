package com.metopsis.spring;

import static org.assertj.core.api.Assertions.assertThat;

import com.metopsis.core.FFmpeg;
import com.metopsis.core.Recipes;
import com.metopsis.engine.JobEngine;
import com.metopsis.engine.JobId;
import com.metopsis.engine.JobState;
import java.nio.file.Path;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.EnableAutoConfiguration;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;
import org.springframework.stereotype.Service;

/** The example of the documentation in a whole application. */
@SpringBootTest
class UsageExampleTest {

    @TempDir
    private Path folder;

    @BeforeAll
    static void requireFFmpeg() {
        InstalledFFmpeg.require();
    }

    @Test
    void takesTheSoundOutOfAFilm(@Autowired Films films, @Autowired FFmpeg ffmpeg, @Autowired JobEngine engine)
            throws Exception {
        Path film = folder.resolve("film.mpg");
        Path sound = folder.resolve("sound.mp3");
        ffmpeg.run(InstalledFFmpeg.quick(film));

        JobId job = films.sound(film, sound);

        assertThat(engine.find(job).orElseThrow().await().state()).isEqualTo(JobState.COMPLETED);
        assertThat(ffmpeg.probe(sound).audioStreams()).hasSize(1);
    }

    @Service
    static class Films {

        private final FFmpeg ffmpeg;
        private final JobEngine engine;

        Films(FFmpeg ffmpeg, JobEngine engine) {
            this.ffmpeg = ffmpeg;
            this.engine = engine;
        }

        JobId sound(Path film, Path target) throws InterruptedException {
            return engine.submit("Sound of " + film.getFileName(), Recipes.audioOnly(ffmpeg.probe(film), target)).id();
        }
    }

    @Configuration(proxyBeanMethods = false)
    @EnableAutoConfiguration
    @Import(Films.class)
    static class Application {}
}
