package com.metopsis.cli.command;

import com.metopsis.cli.client.ServiceException;
import com.metopsis.cli.menu.Texts;
import com.metopsis.cli.protocol.Answer;
import com.metopsis.cli.protocol.Request;
import java.util.concurrent.Callable;
import picocli.CommandLine.Command;
import picocli.CommandLine.ParentCommand;

/** {@code metopsis clear}: empties the list. */
@Command(
        name = "clear",
        mixinStandardHelpOptions = true,
        description = "Takes all finished jobs off the list. Their files stay.")
final class ClearCommand implements Callable<Integer> {

    @ParentCommand
    private MetopsisCommand metopsis;

    @Override
    public Integer call() throws ServiceException {
        Session session = metopsis.session();
        Answer.Cleared cleared = session.connection().ask(new Request.Clear());
        int jobs = cleared.jobs();
        session.say(switch (jobs) {
            case 0 -> "No job was taken off the list.";
            case 1 -> "1 finished job was taken off the list. Its files stay.";
            default -> jobs + " finished jobs were taken off the list. Their files stay.";
        });
        if (cleared.kept() > 0) {
            session.say(Texts.keptJobs(cleared.kept()));
        }
        session.sayIfNotSaved(cleared.isSaved());
        return ExitCode.DONE.number();
    }
}
