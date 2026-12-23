package com.metopsis.cli.command;

import com.metopsis.cli.client.Connection;
import com.metopsis.cli.client.Problem;
import com.metopsis.cli.client.ServiceException;
import com.metopsis.cli.client.StartOptions;
import com.metopsis.cli.client.StartResult;
import com.metopsis.cli.protocol.Answer;
import com.metopsis.cli.protocol.Greeting;
import com.metopsis.cli.protocol.Refusal;
import com.metopsis.cli.protocol.Request;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.util.Optional;
import java.util.OptionalInt;
import picocli.CommandLine.Command;
import picocli.CommandLine.Model.CommandSpec;
import picocli.CommandLine.Option;
import picocli.CommandLine.ParameterException;
import picocli.CommandLine.ParentCommand;
import picocli.CommandLine.Spec;

/** {@code metopsis service}: starts and stops the service itself. */
@Command(name = "service", mixinStandardHelpOptions = true, description = "Starts or stops the service itself.")
final class ServiceCommand implements Runnable {

    private static final Duration END_LIMIT = Duration.ofSeconds(40);
    private static final long PAUSE_MILLIS = 100;

    @ParentCommand
    private MetopsisCommand metopsis;

    @Spec
    private CommandSpec spec;

    @Override
    public void run() {
        throw new ParameterException(spec.commandLine(), "Say what to do: start or stop.");
    }

    @Command(
            name = "start",
            mixinStandardHelpOptions = true,
            description = "Starts the service. The menu and \"start\" do that by themselves.")
    int start(
            @Option(names = "--ffmpeg", paramLabel = "<folder>", description = "Where ffmpeg and ffprobe are.")
                    Optional<Path> ffmpeg,
            @Option(names = "--jobs", paramLabel = "<number>", description = "How many jobs run at once.")
                    Optional<Integer> jobs)
            throws ServiceException {
        if (jobs.filter(number -> number < 1).isPresent()) {
            throw new ParameterException(spec.commandLine(), "At least one job must run at once.");
        }
        Session session = metopsis.session();
        OptionalInt maxRunning = jobs.isPresent() ? OptionalInt.of(jobs.get()) : OptionalInt.empty();
        StartResult result = session.start(new StartOptions(ffmpeg.map(Path::toAbsolutePath), maxRunning));
        Connection service = session.connection();
        Answer.ServiceState state = service.ask(new Request.State());
        session.say(describe(service, state.stopping()));
        try {
            // Unlike the state, only a service of the same version answers this.
            service.ask(new Request.Jobs());
        } catch (ServiceException e) {
            if (e.problem() == Problem.OTHER_VERSION) {
                session.sayProblem(e.getMessage() + " To stop it: metopsis service stop");
                return ExitCode.OTHER_VERSION.number();
            }
            throw e;
        }
        // The service doesn't say which folder it uses, so a named one can't be compared.
        boolean differs = ffmpeg.isPresent() || jobs.filter(number -> number != state.maxRunning()).isPresent();
        if (result == StartResult.WAS_RUNNING && differs) {
            session.sayProblem("It was running already, so the options have no effect. To use them, stop it first:"
                    + " metopsis service stop");
            return ExitCode.FAILED.number();
        }
        return ExitCode.DONE.number();
    }

    @Command(name = "stop", mixinStandardHelpOptions = true, description = "Stops the service and waits for its end.")
    int stop(@Option(names = "--stop-jobs", description = "Does it even if jobs aren't finished, and stops them.")
            boolean stopJobs) throws ServiceException, InterruptedException {
        Session session = metopsis.session();
        Connection service = session.connection();
        Optional<Greeting> process = service.service();
        int stopped;
        try {
            stopped = service.ask(new Request.StopService(stopJobs)).jobs();
        } catch (ServiceException e) {
            if (e.isFor(Refusal.JOBS_UNFINISHED)) {
                session.sayProblem(e.getMessage());
                session.sayProblem("Wait for them, or stop them too: metopsis service stop --stop-jobs");
                return ExitCode.FAILED.number();
            }
            throw e;
        }
        if (!hasEnded(service, process)) {
            session.sayProblem("The service is still ending. Look again in a moment: metopsis status");
            return ExitCode.FAILED.number();
        }
        String jobs = stopped == 0 ? "" : stopped == 1 ? "1 job was stopped. " : stopped + " jobs were stopped. ";
        session.say(jobs + "The service has ended.");
        return ExitCode.DONE.number();
    }

    /** Also waits for the process, because its program files can't be replaced on Windows before that. */
    private static boolean hasEnded(Connection service, Optional<Greeting> process)
            throws ServiceException, InterruptedException {
        Instant limit = Instant.now().plus(END_LIMIT);
        while (Instant.now().isBefore(limit)) {
            if (!isStillStopping(service) && process.map(service::isGone).orElse(true)) {
                return true;
            }
            Thread.sleep(PAUSE_MILLIS);
        }
        return false;
    }

    /** False as well if somebody has started the next one already. */
    private static boolean isStillStopping(Connection service) throws ServiceException {
        try {
            return service.ask(new Request.State()).stopping();
        } catch (ServiceException e) {
            // It may hang up while it ends.
            if (e.problem() == Problem.NO_ANSWER) {
                return true;
            }
            if (e.problem() == Problem.NOT_RUNNING) {
                return false;
            }
            throw e;
        }
    }

    /** Such as {@code The service is running (version 0.1.0, process 18244).} */
    static String describe(Connection service, boolean isStopping) {
        return "The service is " + (isStopping ? "stopping" : "running")
                + service.service()
                        .map(greeting -> " (version " + greeting.version() + ", process " + greeting.process() + ")")
                        .orElse("")
                + ".";
    }
}
