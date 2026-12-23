package com.metopsis.cli.command;

import com.metopsis.cli.client.Connection;
import com.metopsis.cli.client.Problem;
import com.metopsis.cli.client.ServiceException;
import com.metopsis.cli.client.StartOptions;
import com.metopsis.cli.client.StartResult;
import com.metopsis.cli.menu.Texts;
import java.util.function.Function;
import picocli.CommandLine;

/** The service and the two outputs, for all commands. */
final class Session {

    private static final String CRASHED =
            "The last service ended unexpectedly. Its list of jobs is lost, and files that were being written may be"
                    + " incomplete.";

    private final Function<StartOptions, Connection> connections;
    private final CommandLine commandLine;

    Session(Function<StartOptions, Connection> connections, CommandLine commandLine) {
        this.connections = connections;
        this.commandLine = commandLine;
    }

    Connection connection() {
        return connections.apply(StartOptions.NONE);
    }

    /** The service, started if necessary. */
    Connection started() throws ServiceException {
        Connection connection = connection();
        start(connection);
        return connection;
    }

    StartResult start(StartOptions options) throws ServiceException {
        return start(connections.apply(options));
    }

    private StartResult start(Connection connection) throws ServiceException {
        StartResult result = connection.start();
        if (result == StartResult.STARTED_AFTER_CRASH) {
            sayProblem(CRASHED);
        }
        return result;
    }

    /** Names of files can hold anything, also commands for the terminal. */
    void say(String line) {
        commandLine.getOut().println(Texts.clean(line));
        commandLine.getOut().flush();
    }

    void sayProblem(String line) {
        commandLine.getErr().println(Texts.clean(line));
        commandLine.getErr().flush();
    }

    /** Explains a problem with the service. */
    int fail(ServiceException problem) {
        boolean hasCrashed = problem.problem() == Problem.NOT_RUNNING && connection().hasCrashed();
        sayProblem(hasCrashed ? CRASHED : problem.getMessage());
        if (hasCrashed) {
            connection().forgetCrash();
        }
        return ExitCode.of(problem.problem()).number();
    }
}
