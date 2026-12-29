package com.metopsis.spring;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;

import com.metopsis.core.FFmpeg;
import com.metopsis.core.FFmpegUnavailableException;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.regex.Pattern;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.WebApplicationType;
import org.springframework.boot.autoconfigure.EnableAutoConfiguration;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/** As an application finds the starter: through the files in the jar. */
@ExtendWith(OutputCaptureExtension.class)
class ApplicationStartTest {

    /** Only settings have a description here, not their groups. */
    private static final Pattern SETTING =
            Pattern.compile("\"name\": \"([^\"]+)\",\\s*\"type\": \"[^\"]+\",\\s*\"description\": \"[^\"]+\\.\"");

    @TempDir
    private Path empty;

    @Test
    void saysWhatToDoWithoutFFmpeg(CapturedOutput output) {
        SpringApplication application = new SpringApplication(Application.class);
        application.setWebApplicationType(WebApplicationType.NONE);

        assertThatExceptionOfType(Exception.class)
                .isThrownBy(() -> application.run("--metopsis.ffmpeg.home=" + empty))
                .withRootCauseInstanceOf(FFmpegUnavailableException.class);

        assertThat(output.getAll().replace("\r", ""))
                .contains("APPLICATION FAILED TO START", empty.toString())
                .contains("""
                        Action:

                        Install FFmpeg and put it on the PATH, or set the property metopsis.ffmpeg.home to the folder \
                        that holds ffmpeg and ffprobe.
                        To start without FFmpeg, set metopsis.enabled=false. Then there are no FFmpeg and JobEngine \
                        beans, so nothing may inject them.
                        """);
    }

    /** The properties of the starter change nothing for it. */
    @Test
    void givesNoAdviceForAnFFmpegOfTheApplication(CapturedOutput output) {
        SpringApplication application = new SpringApplication(ApplicationWithItsOwnFFmpeg.class);
        application.setWebApplicationType(WebApplicationType.NONE);

        assertThatExceptionOfType(Exception.class)
                .isThrownBy(() -> application.run("--folder=" + empty))
                .withRootCauseInstanceOf(FFmpegUnavailableException.class);

        assertThat(output).contains("FFmpeg was expected in").doesNotContain("metopsis.ffmpeg.home");
    }

    /** Editors show it while somebody writes the settings. */
    @Test
    void describesEverySetting() throws IOException {
        String json;
        try (InputStream file = MetopsisProperties.class.getResourceAsStream(
                "/META-INF/spring-configuration-metadata.json")) {
            json = new String(file.readAllBytes(), StandardCharsets.UTF_8);
        }

        assertThat(SETTING.matcher(json).results().map(setting -> setting.group(1)))
                .containsExactlyInAnyOrder("metopsis.enabled", "metopsis.ffmpeg.home", "metopsis.engine.max-running",
                        "metopsis.engine.kept-finished", "metopsis.engine.max-on-graphics-card",
                        "management.health.metopsis.enabled");
        assertThat(json.replace(" ", ""))
                .contains("\"defaultValue\":true", "\"defaultValue\":2", "\"defaultValue\":100");
    }

    @Configuration(proxyBeanMethods = false)
    @EnableAutoConfiguration
    static class Application {}

    @Configuration(proxyBeanMethods = false)
    @EnableAutoConfiguration
    static class ApplicationWithItsOwnFFmpeg {

        @Bean
        FFmpeg mine(@Value("${folder}") Path folder) {
            return FFmpeg.in(folder);
        }
    }
}
