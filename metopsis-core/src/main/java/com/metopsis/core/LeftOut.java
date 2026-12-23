package com.metopsis.core;

import java.nio.file.Path;
import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/** Says what a recipe leaves out of a film. */
final class LeftOut {

    private static final Logger LOG = LoggerFactory.getLogger(LeftOut.class);

    private LeftOut() {}

    /** FFmpeg would show them at a wrong time. */
    static void warnAboutSubtitles(List<MediaInfo> films, Path target) {
        int tracks = films.stream().mapToInt(film -> film.subtitleStreams().size()).sum();
        if (tracks > 0) {
            LOG.warn("Subtitles are left out of {}: the film has {} of these tracks.", target, tracks);
        }
    }
}
