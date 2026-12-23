package com.metopsis.cli.command;

import com.metopsis.cli.client.ServiceException;
import com.metopsis.cli.protocol.Answer;
import com.metopsis.cli.protocol.Request;
import java.util.Locale;
import java.util.concurrent.Callable;
import picocli.CommandLine.Command;
import picocli.CommandLine.ParentCommand;

/** {@code metopsis list}: all jobs. */
@Command(
        name = "list",
        mixinStandardHelpOptions = true,
        description = "Lists all jobs, in the order in which they were added.")
final class ListCommand implements Callable<Integer> {

    @ParentCommand
    private MetopsisCommand metopsis;

    @Override
    public Integer call() throws ServiceException {
        Session session = metopsis.session();
        Answer.JobList list = session.connection().ask(new Request.Jobs());
        session.sayWhatIsWrong(list);
        list.jobs().forEach(job -> session.say(String.format(
                Locale.ROOT,
                "%2d  %-11s  %5s  %s", job.number(), JobTexts.state(job.state()), JobTexts.percent(job), job.name())));
        return ExitCode.DONE.number();
    }
}
