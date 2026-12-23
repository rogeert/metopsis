package com.metopsis.cli.service;

import com.metopsis.cli.protocol.Home;
import com.metopsis.cli.protocol.PrivateFolder;
import com.metopsis.cli.protocol.ServiceExit;
import com.metopsis.cli.protocol.UnsafeFolderException;
import com.metopsis.core.FFmpeg;
import com.metopsis.core.FFmpegUnavailableException;
import com.metopsis.engine.EngineSettings;
import java.io.IOException;
import java.net.SocketException;
import java.nio.channels.FileChannel;
import java.nio.channels.FileLock;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/** The process of the service. The client starts it; people don't. */
public final class ServiceMain {

    /** Stands for an argument that wasn't named, because Windows drops empty ones. */
    public static final String NOT_NAMED = "-";

    private ServiceMain() {}

    /**
     * Runs the service until it is asked to stop.
     *
     * @param arguments how many jobs run at once, and the folder of FFmpeg, if they were named; otherwise
     *     {@link #NOT_NAMED}
     */
    public static void main(String[] arguments) {
        System.exit(run(Home.of(System.getenv()), arguments[0], arguments[1]).code());
    }

    private static ServiceExit run(Home home, String maxRunning, String ffmpegFolder) {
        if (OperatingSystem.hasAdministratorRights()) {
            return ServiceExit.TOO_MANY_RIGHTS;
        }
        OperatingSystem.leaveTerminal();
        try {
            PrivateFolder.prepare(home.folder());
        } catch (UnsafeFolderException e) {
            return ServiceExit.UNSAFE_FOLDER;
        } catch (IOException e) {
            return ServiceExit.NO_ACCESS;
        }
        try (FileChannel file = FileChannel.open(home.lock(), StandardOpenOption.CREATE, StandardOpenOption.WRITE);
                FileLock lock = file.tryLock()) {
            return lock == null ? ServiceExit.ALREADY_RUNNING : runLocked(home, maxRunning, ffmpegFolder);
        } catch (IOException e) {
            return ServiceExit.NO_ACCESS;
        }
    }

    private static ServiceExit runLocked(Home home, String maxRunning, String ffmpegFolder) throws IOException {
        ServiceLog.open(home);
        Logger log = LoggerFactory.getLogger(ServiceMain.class);
        try {
            EngineSettings defaults = EngineSettings.defaults();
            EngineSettings settings =
                    maxRunning.equals(NOT_NAMED) ? defaults : defaults.withMaxRunning(Integer.parseInt(maxRunning));
            FFmpeg ffmpeg = ffmpegFolder.equals(NOT_NAMED) ? FFmpeg.find() : FFmpeg.in(Path.of(ffmpegFolder));
            return run(home, ffmpeg, settings, log);
        } catch (FFmpegUnavailableException e) {
            log.error("FFmpeg can't be used.", e);
            return ServiceExit.NO_FFMPEG;
        } catch (SocketException e) {
            log.error("The socket {} can't be made.", home.socket(), e);
            return ServiceExit.NO_SOCKET;
        } catch (IOException | InterruptedException | RuntimeException e) {
            log.error("The service failed.", e);
            return ServiceExit.FAILED;
        }
    }

    private static ServiceExit run(Home home, FFmpeg ffmpeg, EngineSettings settings, Logger log)
            throws IOException, InterruptedException {
        Service service;
        try {
            service = new Service(ffmpeg, settings, home);
        } catch (JobListFile.NewerVersionException e) {
            log.error("The list {} can't be used.", home.jobs(), e);
            return ServiceExit.NEWER_LIST;
        } catch (IOException e) {
            log.error("The list {} can't be read.", home.jobs(), e);
            return ServiceExit.UNREADABLE_LIST;
        }
        service.run(home);
        return ServiceExit.ENDED;
    }
}
