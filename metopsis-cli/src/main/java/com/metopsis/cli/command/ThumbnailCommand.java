package com.metopsis.cli.command;

import com.metopsis.cli.client.ServiceException;
import com.metopsis.cli.protocol.Settings;
import java.time.Duration;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.Callable;
import picocli.CommandLine.ArgGroup;
import picocli.CommandLine.Command;
import picocli.CommandLine.Mixin;
import picocli.CommandLine.Option;
import picocli.CommandLine.Parameters;
import picocli.CommandLine.ParentCommand;

/** {@code metopsis thumbnail}: pictures of a film. */
@Command(
        name = "thumbnail",
        mixinStandardHelpOptions = true,
        description = "Makes one or several pictures of a film.",
        footer = {
            "",
            "  metopsis thumbnail holiday.mp4 holiday.jpg --at 1:30",
            "  metopsis thumbnail holiday.mp4 holiday.jpg --count 12"
        })
final class ThumbnailCommand implements Callable<Integer> {

    @ParentCommand
    private MetopsisCommand metopsis;

    @Mixin
    private JobOptions job;

    @Parameters(index = "0", paramLabel = "<film>", description = "The film.")
    private String film;

    @Parameters(
            index = "1",
            paramLabel = "<picture>",
            description = "Such as .jpg or .png. Several get this name with numbers, such as holiday-01.jpg.")
    private String picture;

    @ArgGroup
    private Which which = new Which();

    @Option(names = "--width", paramLabel = "<pixels>", description = "At most so wide. Usually as in the film.")
    private Optional<Long> width = Optional.empty();

    /** One of them at most. */
    static final class Which {

        @Option(
                names = "--at",
                paramLabel = "<time>",
                description = "The time in the film, such as 1:30. Usually after a tenth of it.")
        private Optional<Duration> at = Optional.empty();

        @Option(names = "--count", paramLabel = "<number>", description = "So many, spread over the film.")
        private Optional<Integer> count = Optional.empty();
    }

    @Override
    public Integer call() throws ServiceException, InterruptedException {
        // One is the usual picture, as in the menu.
        Settings settings = job.settings(() -> which.count.filter(count -> count != 1).isPresent()
                ? new Settings.Pictures(which.count.get(), width) : new Settings.OnePicture(which.at, width));
        return job.add(metopsis.session(), List.of(film), picture, settings);
    }
}
