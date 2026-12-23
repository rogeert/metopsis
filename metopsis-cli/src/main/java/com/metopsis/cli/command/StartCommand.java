package com.metopsis.cli.command;

import com.metopsis.cli.client.ServiceException;
import com.metopsis.cli.protocol.EncodeOn;
import com.metopsis.cli.protocol.Picture;
import com.metopsis.cli.protocol.PictureSize;
import com.metopsis.cli.protocol.Quality;
import com.metopsis.cli.protocol.Settings;
import com.metopsis.cli.protocol.Sound;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.Callable;
import picocli.CommandLine.Command;
import picocli.CommandLine.Mixin;
import picocli.CommandLine.Model.CommandSpec;
import picocli.CommandLine.Option;
import picocli.CommandLine.ParameterException;
import picocli.CommandLine.Parameters;
import picocli.CommandLine.ParentCommand;
import picocli.CommandLine.Spec;

/** {@code metopsis start}: adds a job. */
@Command(
        name = "start",
        mixinStandardHelpOptions = true,
        description = "Adds a job. Starts the service if necessary.",
        footer = {
            "",
            "With --replace, other files of a numbered series stay, and a folder is only replaced if it is from --hls.",
            "",
            "FFmpeg options can follow after --, instead of --video, --quality and --audio:",
            "  metopsis start film.mkv small.mp4 -- -vf scale=1280:-2 -c:a copy"
        })
final class StartCommand implements Callable<Integer> {

    private static final String END_OF_OPTIONS = "--";

    @ParentCommand
    private MetopsisCommand metopsis;

    @Spec
    private CommandSpec spec;

    @Parameters(index = "0", paramLabel = "<input>", description = "A film, a sound file or an address.")
    private String input;

    @Parameters(
            index = "1",
            paramLabel = "<output>",
            description = "The new file, whose ending decides the format, or the folder for --hls.")
    private String output;

    @Parameters(index = "2..*", hidden = true)
    private List<String> options = new ArrayList<>();

    @Option(names = "--video", paramLabel = "<codec>", description = "h264 (usual), h265, copy or none.")
    private Picture picture;

    @Option(names = "--quality", paramLabel = "<quality>", description = "high, normal (usual) or small.")
    private Quality quality;

    @Option(names = "--audio", paramLabel = "<codec>", description = "aac (usual), opus, flac, copy or none.")
    private Sound sound;

    @Option(names = "--hls", description = "Makes a folder for streaming, with the film in several sizes.")
    private boolean streaming;

    @Option(
            names = JobOptions.GRAPHICS_CARD,
            description = JobOptions.GRAPHICS_CARD_TEXT)
    private boolean onGraphicsCard;

    @Mixin
    private JobOptions job;

    @Override
    public Integer call() throws ServiceException, InterruptedException {
        Settings settings = settings();
        if (onGraphicsCard) {
            settings = onGraphicsCard(settings);
        }
        return job.add(metopsis.session(), List.of(input), output, settings);
    }

    private Settings onGraphicsCard(Settings settings) {
        if (!settings.canUseGraphicsCard()) {
            throw new ParameterException(
                    spec.commandLine(), "--graphics-card only works with --hls, or with --video h264 or h265.");
        }
        return settings.on(EncodeOn.GRAPHICS_CARD);
    }

    private Settings settings() {
        boolean hasChoices = picture != null || quality != null || sound != null;
        List<String> typed = spec.commandLine().getParseResult().originalArgs();
        int end = typed.indexOf(END_OF_OPTIONS);
        // Otherwise a third name before -- would become an output of FFmpeg, which nothing checks.
        if (end >= 0 && typed.size() - end - 1 != options.size()) {
            throw new ParameterException(
                    spec.commandLine(), "Exactly one input and one output must stand before --.");
        }
        if (streaming && (hasChoices || end >= 0)) {
            throw new ParameterException(
                    spec.commandLine(), "--hls can't be used together with other settings or FFmpeg options.");
        }
        if (end < 0) {
            if (!options.isEmpty()) {
                throw new ParameterException(
                        spec.commandLine(),
                        "Only one input and one output can be named. FFmpeg options must follow after --.");
            }
            if (streaming) {
                return new Settings.Streaming();
            }
            return job.settings(() -> new Settings.Codecs(
                    Optional.ofNullable(picture).orElse(Picture.H264),
                    Optional.ofNullable(quality).orElse(Quality.NORMAL),
                    PictureSize.ORIGINAL,
                    Optional.ofNullable(sound).orElse(Sound.AAC)));
        }
        if (hasChoices) {
            throw new ParameterException(
                    spec.commandLine(), "--video, --quality and --audio can't be used together with FFmpeg options.");
        }
        return new Settings.Options(options);
    }
}
