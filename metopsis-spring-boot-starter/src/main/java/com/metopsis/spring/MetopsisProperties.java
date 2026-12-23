package com.metopsis.spring;

import java.nio.file.Path;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * The settings of an application for Metopsis.
 *
 * @param enabled Whether to add FFmpeg and the job engine to the application. Only true or false.
 */
@ConfigurationProperties(MetopsisProperties.PREFIX)
record MetopsisProperties(
        @DefaultValue("true") boolean enabled, @DefaultValue Ffmpeg ffmpeg, @DefaultValue Engine engine) {

    static final String PREFIX = "metopsis";
    static final String ENABLED = "enabled";
    static final String MAX_RUNNING = PREFIX + ".engine.max-running";
    static final String KEPT_FINISHED = PREFIX + ".engine.kept-finished";

    /**
     * Which FFmpeg to use.
     *
     * @param home Folder that holds ffmpeg and ffprobe, or whose bin folder does. Without it, they are looked for on
     *     the PATH.
     */
    record Ffmpeg(Path home) {}

    /**
     * How the job engine works. The defaults are those of the engine; a test compares them.
     *
     * @param maxRunning How many jobs may run at once, at least 1.
     * @param keptFinished How many finished jobs the engine still lists, at least 0.
     */
    record Engine(@DefaultValue("2") int maxRunning, @DefaultValue("100") int keptFinished) {}
}
