package com.metopsis.cli.command;

import com.metopsis.cli.client.ServiceException;
import com.metopsis.cli.protocol.Settings;
import java.util.List;
import java.util.concurrent.Callable;
import picocli.CommandLine.Command;
import picocli.CommandLine.Mixin;
import picocli.CommandLine.Parameters;
import picocli.CommandLine.ParentCommand;

/** {@code metopsis audio}: only the sound. */
@Command(
        name = "audio",
        mixinStandardHelpOptions = true,
        description = "Takes the sound out of a film. Changes nothing if the format allows it.",
        footer = {
            "",
            "  metopsis audio holiday.mp4 holiday.mp3"
        })
final class AudioCommand implements Callable<Integer> {

    @ParentCommand
    private MetopsisCommand metopsis;

    @Mixin
    private JobOptions job;

    @Parameters(index = "0", paramLabel = "<input>", description = "A film or a sound file.")
    private String input;

    @Parameters(index = "1", paramLabel = "<output>", description = "Such as .m4a, .mp3, .opus, .flac or .wav.")
    private String output;

    @Override
    public Integer call() throws ServiceException, InterruptedException {
        return job.add(metopsis.session(), List.of(input), output, new Settings.Audio());
    }
}
