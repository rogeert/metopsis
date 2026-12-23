package com.metopsis.cli.command;

import com.metopsis.cli.client.Connection;
import com.metopsis.cli.client.ServiceException;
import com.metopsis.cli.menu.Texts;
import com.metopsis.cli.protocol.Answer;
import com.metopsis.cli.protocol.JobRow;
import com.metopsis.cli.protocol.Request;
import com.metopsis.cli.protocol.Writer;
import java.util.Optional;
import java.util.concurrent.Callable;
import picocli.CommandLine.Command;
import picocli.CommandLine.Parameters;
import picocli.CommandLine.ParentCommand;

/** {@code metopsis status}: the service, or one job. */
@Command(name = "status", mixinStandardHelpOptions = true, description = "Shows how the service or one job is.")
final class StatusCommand implements Callable<Integer> {

    @ParentCommand
    private MetopsisCommand metopsis;

    @Parameters(arity = "0..1", paramLabel = "<number>", description = "The number of a job. Without it: the service.")
    private Optional<Long> number = Optional.empty();

    @Override
    public Integer call() throws ServiceException {
        Session session = metopsis.session();
        Connection service = session.connection();
        if (number.isPresent()) {
            String run = service.ask(new Request.Jobs()).run();
            describe(session, service.ask(new Request.Details(run, number.get())));
        } else {
            Answer.ServiceState state = service.ask(new Request.State());
            session.say(ServiceCommand.describe(service, state.stopping()));
            session.say(state.running() + (state.running() == 1 ? " job is running, " : " jobs are running, ")
                    + state.waiting() + (state.waiting() == 1 ? " is waiting, " : " are waiting, ")
                    + state.finished() + (state.finished() == 1 ? " has finished." : " have finished."));
        }
        return ExitCode.DONE.number();
    }

    private static void describe(Session session, Answer.JobDetails details) {
        JobRow job = details.row();
        session.say("Job " + job.number() + ": " + job.name());
        session.say("State:    " + JobTexts.describeState(job));
        if (JobTexts.isMoving(job)) {
            session.say("Progress: " + JobTexts.percent(job)
                    + job.timeLeft().map(left -> ", about " + Texts.duration(left) + " left").orElse(""));
        }
        switch (details.writer()) {
            case Writer.Process(long id) -> session.say(
                    "Its FFmpeg is still writing the output: process " + id + ". Metopsis leaves it alone.");
            case Writer.Unknown() -> session.say("FFmpeg may still be writing the output. Check it yourself.");
            case Writer.Nobody() -> { }
        }
        session.say("Input:    " + details.input());
        session.say("Output:   " + details.output());
        details.errors().forEach(error -> session.say("FFmpeg:   " + error));
    }
}
