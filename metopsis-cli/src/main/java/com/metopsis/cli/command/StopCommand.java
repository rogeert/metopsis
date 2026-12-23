package com.metopsis.cli.command;

import com.metopsis.cli.client.Connection;
import com.metopsis.cli.client.ServiceException;
import com.metopsis.cli.protocol.Answer;
import com.metopsis.cli.protocol.Request;
import java.util.concurrent.Callable;
import picocli.CommandLine.ArgGroup;
import picocli.CommandLine.Command;
import picocli.CommandLine.Option;
import picocli.CommandLine.Parameters;
import picocli.CommandLine.ParentCommand;

/** {@code metopsis stop}: ends jobs. */
@Command(
        name = "stop",
        mixinStandardHelpOptions = true,
        description = "Stops a job, or all. Files of running jobs end early, but can be played.")
final class StopCommand implements Callable<Integer> {

    @ParentCommand
    private MetopsisCommand metopsis;

    @ArgGroup(multiplicity = "1")
    private Target target;

    /** One of the two. */
    private static final class Target {
        @Parameters(paramLabel = "<number>", description = "The number of the job.")
        private Long number;

        @Option(names = "--all", required = true, description = "Stops all jobs.")
        private boolean all;
    }

    @Override
    public Integer call() throws ServiceException {
        Session session = metopsis.session();
        Connection service = session.connection();
        if (target.all) {
            Answer.JobsStopping jobs = service.ask(new Request.StopAll());
            session.say(jobs.stopping() + (jobs.stopping() == 1 ? " job is stopping, " : " jobs are stopping, ")
                    + jobs.cancelled() + (jobs.cancelled() == 1 ? " was cancelled." : " were cancelled."));
            session.sayIfNotSaved(jobs.isSaved() || jobs.cancelled() == 0);
            return ExitCode.DONE.number();
        }
        String run = service.ask(new Request.Jobs()).run();
        Answer.JobsStopping jobs = service.ask(new Request.StopJob(run, target.number));
        String effect = jobs.stopping() > 0 ? " is stopping." : jobs.cancelled() > 0 ? " was cancelled."
                : " had ended already.";
        session.say("Job " + target.number + effect);
        session.sayIfNotSaved(jobs.isSaved() || jobs.cancelled() == 0);
        return ExitCode.DONE.number();
    }
}
