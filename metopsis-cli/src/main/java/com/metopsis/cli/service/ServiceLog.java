package com.metopsis.cli.service;

import com.metopsis.cli.protocol.Home;
import com.metopsis.core.FFmpeg;
import com.metopsis.engine.JobEngine;
import java.io.IOException;
import java.util.List;
import java.util.logging.FileHandler;
import java.util.logging.Handler;
import java.util.logging.Level;
import java.util.logging.LogManager;
import java.util.logging.Logger;
import java.util.logging.SimpleFormatter;
import java.util.stream.Stream;

/** Sends all log messages of this process to the files of the service, and nowhere else. */
final class ServiceLog {

    private static final int BYTES_PER_FILE = 1 << 20;
    private static final int FILES = 3;

    /** {@code %g} is the number of the file: 0 is the newest. */
    private static final String FILE_PATTERN = "service-%g.log";

    /** The parts of core and the engine that log a film's name. The clients say the same to the user. */
    private static final List<Logger> NAMING_FILES = Stream.of(
                    FFmpeg.class.getPackageName() + ".HdrFormat",
                    FFmpeg.class.getPackageName() + ".LeftOut",
                    JobEngine.class.getPackageName() + ".JobLog")
            .map(Logger::getLogger).toList();

    private ServiceLog() {}

    static void open(Home home) throws IOException {
        LogManager.getLogManager().reset();
        String folder = home.folder().toString().replace("%", "%%");
        Handler file = new FileHandler(folder + "/" + FILE_PATTERN, BYTES_PER_FILE, FILES, true);
        file.setFormatter(new SimpleFormatter());
        Logger root = Logger.getLogger("");
        // Not lower: core then logs whole command lines, which can contain passwords.
        root.setLevel(Level.INFO);
        root.addHandler(file);
        // Names can be private.
        NAMING_FILES.forEach(logger -> logger.setLevel(Level.SEVERE));
    }
}
