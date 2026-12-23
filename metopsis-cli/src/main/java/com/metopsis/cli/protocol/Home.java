package com.metopsis.cli.protocol;

import java.nio.file.Path;
import java.util.Map;

/**
 * The folder of the service, with everything it needs.
 *
 * @param folder a full path
 */
public record Home(Path folder) {

    /** The environment variable that names another folder. */
    public static final String VARIABLE = "METOPSIS_HOME";

    private static final String USER_HOME = "user.home";
    private static final String DEFAULT_NAME = ".metopsis";

    /** Makes the path a full one. */
    public Home {
        folder = folder.toAbsolutePath().normalize();
    }

    /** The folder that the environment names, or {@code .metopsis} in the folder of the user. */
    public static Home of(Map<String, String> environment) {
        String named = environment.getOrDefault(VARIABLE, "");
        return new Home(
                named.isBlank() ? Path.of(System.getProperty(USER_HOME), DEFAULT_NAME) : Path.of(named.strip()));
    }

    /** Where clients connect. */
    public Path socket() {
        return folder.resolve("service.sock");
    }

    /** Locked while a service runs. */
    public Path lock() {
        return folder.resolve("service.lock");
    }

    /** Says which process the service is. It is left behind if the service ends without being asked to. */
    public Path state() {
        return folder.resolve("service.state");
    }

    /** The saved list of jobs. Only the service may open it: on Windows, an open file can't be replaced. */
    public Path jobs() {
        return folder.resolve("jobs.dat");
    }

    /** The newest part of the log. */
    public Path log() {
        return folder.resolve("service-0.log");
    }
}
