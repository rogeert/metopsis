package com.metopsis.cli.command;

import com.metopsis.cli.client.Connection;
import com.metopsis.cli.client.Problem;
import com.metopsis.cli.client.ServiceException;
import com.metopsis.cli.client.StartOptions;
import com.metopsis.cli.client.StartResult;
import com.metopsis.cli.menu.Texts;
import com.metopsis.cli.protocol.Answer;
import com.metopsis.cli.protocol.Request;
import java.util.function.Function;
import picocli.CommandLine;

/** The service and the two outputs, for all commands. */
final class Session {

    private static final String HOW_TO_SEE_JOBS =
            "To see the list of jobs: metopsis service start.";
    private static final String WAITING_GO_ON = " Jobs that were waiting go on then.";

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
        if (result == StartResult.STARTED) {
            sayWhatWasFound(connection.ask(new Request.Jobs()));
        }
        return result;
    }

    private void sayWhatWasFound(Answer.JobList list) {
        if (list.interrupted() > 0) {
            sayProblem("The last service ended unexpectedly. "
                    + (list.interrupted() == 1 ? "1 job was" : list.interrupted() + " jobs were")
                    + " interrupted: metopsis list");
        }
        sayWhatIsWrong(list);
    }

    /** Problems with the saved list. */
    void sayWhatIsWrong(Answer.JobList list) {
        list.damagedList().ifPresent(copy ->
                sayProblem("The saved list of jobs was damaged, so it started empty. The damaged file: " + copy));
        if (!list.isSaved()) {
            sayProblem("The list of jobs can't be saved, so no job starts. The disk may be full.");
        }
    }

    /** @param isSaved whether the change could be saved */
    void sayIfNotSaved(boolean isSaved) {
        if (!isSaved) {
            sayProblem("The list of jobs can't be saved. If that lasts until the service ends, these jobs come back.");
        }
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
        sayProblem(problem.getMessage());
        if (problem.problem() == Problem.NOT_RUNNING) {
            // An orderly end leaves no job waiting.
            sayProblem(HOW_TO_SEE_JOBS + (connection().hasCrashed() ? WAITING_GO_ON : ""));
        }
        return ExitCode.of(problem.problem()).number();
    }
}
