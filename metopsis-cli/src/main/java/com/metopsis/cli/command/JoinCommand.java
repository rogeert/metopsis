package com.metopsis.cli.command;

import com.metopsis.cli.client.ServiceException;
import com.metopsis.cli.protocol.Settings;
import java.util.List;
import java.util.concurrent.Callable;
import picocli.CommandLine.Command;
import picocli.CommandLine.Mixin;
import picocli.CommandLine.Option;
import picocli.CommandLine.Parameters;
import picocli.CommandLine.ParentCommand;

/** {@code metopsis join}: several films in one. */
@Command(
        name = "join",
        mixinStandardHelpOptions = true,
        description = "Joins films into one, in the order in which you name them.",
        footer = {
            "",
            "The new film gets the size of the first one. Others get black bars if needed.",
            "  metopsis join beach.mp4 party.mp4 --output all.mp4"
        })
final class JoinCommand implements Callable<Integer> {

    @ParentCommand
    private MetopsisCommand metopsis;

    @Mixin
    private JobOptions job;

    @Parameters(arity = "2..*", paramLabel = "<film>", description = "At least two films.")
    private List<String> films;

    @Option(names = "--output", required = true, paramLabel = "<file>", description = "The new film.")
    private String output;

    @Option(names = JobOptions.GRAPHICS_CARD, description = JobOptions.GRAPHICS_CARD_TEXT)
    private boolean onGraphicsCard;

    @Override
    public Integer call() throws ServiceException, InterruptedException {
        return job.add(
                metopsis.session(), films, output, new Settings.Join(JobOptions.encodeOn(onGraphicsCard)));
    }
}
