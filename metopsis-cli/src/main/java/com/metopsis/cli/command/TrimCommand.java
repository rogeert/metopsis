package com.metopsis.cli.command;

import com.metopsis.cli.client.ServiceException;
import com.metopsis.cli.protocol.Cut;
import com.metopsis.cli.protocol.Settings;
import java.time.Duration;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.Callable;
import picocli.CommandLine.ArgGroup;
import picocli.CommandLine.Command;
import picocli.CommandLine.Mixin;
import picocli.CommandLine.Model.CommandSpec;
import picocli.CommandLine.Option;
import picocli.CommandLine.ParameterException;
import picocli.CommandLine.Parameters;
import picocli.CommandLine.ParentCommand;
import picocli.CommandLine.Spec;

/** {@code metopsis trim}: a part of a film or a sound file. */
@Command(
        name = "trim",
        mixinStandardHelpOptions = true,
        description = "Cuts out a part of a film or a sound file.",
        footer = {
            "",
            "Times are 90, 1:30 or 1:02:03.5.",
            "  metopsis trim holiday.mp4 beach.mp4 --from 2:00 --to 5:00"
        })
final class TrimCommand implements Callable<Integer> {

    @ParentCommand
    private MetopsisCommand metopsis;

    @Mixin
    private JobOptions job;

    @Parameters(index = "0", paramLabel = "<input>", description = "A film or a sound file.")
    private String input;

    @Parameters(index = "1", paramLabel = "<output>", description = "The new file, whose ending decides the format.")
    private String output;

    @Option(names = "--from", paramLabel = "<time>", description = "Where the part starts. Usually at the beginning.")
    private Optional<Duration> from = Optional.empty();

    @ArgGroup
    private End end = new End();

    @ArgGroup
    private How how = new How();

    @Spec
    private CommandSpec spec;

    /** One of them at most. */
    static final class End {

        @Option(names = "--to", paramLabel = "<time>", description = "Where the part ends. Usually at the end.")
        private Optional<Duration> to = Optional.empty();

        @Option(names = "--length", paramLabel = "<time>", description = "How long the part is.")
        private Optional<Duration> length = Optional.empty();
    }

    /** One of them at most. */
    static final class How {

        @Option(
                names = "--fast",
                description = "Copies without loss of quality. Can start a few seconds before the time you typed.")
        private boolean fast;

        @Option(names = JobOptions.GRAPHICS_CARD, description = JobOptions.GRAPHICS_CARD_TEXT)
        private boolean onGraphicsCard;
    }

    @Override
    public Integer call() throws ServiceException, InterruptedException {
        if (from.isEmpty() && end.to.isEmpty() && end.length.isEmpty()) {
            throw new ParameterException(spec.commandLine(), "Say which part: --from, --to or --length.");
        }
        Duration start = from.orElse(Duration.ZERO);
        Settings settings = job.settings(() -> new Settings.Trim(
                start, end.to.or(() -> end.length.map(start::plus)), how.fast ? Cut.FAST : Cut.EXACT,
                JobOptions.encodeOn(how.onGraphicsCard)));
        return job.add(metopsis.session(), List.of(input), output, settings);
    }
}
