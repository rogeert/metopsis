package com.metopsis.cli.command;

import com.metopsis.cli.client.Connection;
import com.metopsis.cli.client.LengthOptions;
import com.metopsis.cli.client.Problem;
import com.metopsis.cli.client.ServiceException;
import com.metopsis.cli.protocol.Answer;
import com.metopsis.cli.protocol.EncodeOn;
import com.metopsis.cli.protocol.IfTaken;
import com.metopsis.cli.protocol.JobRow;
import com.metopsis.cli.protocol.JobStatus;
import com.metopsis.cli.protocol.Locations;
import com.metopsis.cli.protocol.NewJob;
import com.metopsis.cli.protocol.Picture;
import com.metopsis.cli.protocol.PictureSize;
import com.metopsis.cli.protocol.Quality;
import com.metopsis.cli.protocol.Refusal;
import com.metopsis.cli.protocol.Request;
import com.metopsis.cli.protocol.Settings;
import com.metopsis.cli.protocol.Sound;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.Callable;
import picocli.CommandLine.Command;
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
            "FFmpeg options can follow after --, instead of --video, --quality and --audio:",
            "  metopsis start film.mkv small.mp4 -- -vf scale=1280:-2 -c:a copy"
        })
final class StartCommand implements Callable<Integer> {

    private static final String END_OF_OPTIONS = "--";
    private static final long PAUSE_MILLIS = 300;

    /** On a busy computer, a single answer can come late although the job goes on. */
    private static final Duration PATIENCE = Duration.ofSeconds(30);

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
            names = "--graphics-card",
            description = "Encodes on an NVIDIA graphics card: much faster, larger file. Fails without one.")
    private boolean onGraphicsCard;

    @Option(names = "--replace", description = "Replaces output files that exist."
            + " Others of a numbered series stay. A folder only if it is from --hls.")
    private boolean replace;

    @Option(names = "--wait", description = "Waits until the job has ended. Ctrl+C ends only the waiting.")
    private boolean wait;

    @Override
    public Integer call() throws ServiceException, InterruptedException {
        Session session = metopsis.session();
        String source = fullPath(input);
        String target = fullPath(output);
        Settings settings = settings();
        if (onGraphicsCard) {
            settings = onGraphicsCard(settings);
        }
        Connection service = session.started();
        Answer.Probed probed = service.ask(new Request.Probe(source));
        NewJob job = new NewJob(
                source, target, replace ? IfTaken.REPLACE : IfTaken.REFUSE, settings,
                LengthOptions.lengthOfResult(settings, probed.media().length()));
        Answer.Added added;
        try {
            added = service.ask(new Request.Submit(job));
        } catch (ServiceException e) {
            if (e.isFor(Refusal.OUTPUT_EXISTS)) {
                session.sayProblem(e.getMessage() + " Choose another name, or add --replace.");
                return ExitCode.FAILED.number();
            }
            if (e.isAboutGraphicsCard()) {
                session.sayProblem(e.getMessage() + " Leave out --graphics-card to use the processor.");
                if (!e.detail().isBlank()) {
                    session.sayProblem("FFmpeg said: " + e.detail());
                }
                return ExitCode.FAILED.number();
            }
            throw e;
        }
        int leftOut = probed.media().unsupportedSubtitles();
        if (streaming && leftOut > 0) {
            session.say("Subtitle tracks left out, because streaming can't have their format: " + leftOut);
        }
        String name = Locations.nameOf(source);
        String effect = added.state() == JobStatus.WAITING ? " is waiting: " : " started: ";
        session.say("Job " + added.number() + effect + name);
        return wait ? waitFor(session, service, added.number()) : ExitCode.DONE.number();
    }

    /** The service runs in another folder. */
    private String fullPath(String location) {
        try {
            return Locations.isAddress(location) ? location : Path.of(location).toAbsolutePath().toString();
        } catch (InvalidPathException e) {
            throw new ParameterException(spec.commandLine(), "This can't be a file: " + location, e);
        }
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
            try {
                return new Settings.Codecs(
                        Optional.ofNullable(picture).orElse(Picture.H264),
                        Optional.ofNullable(quality).orElse(Quality.NORMAL),
                        PictureSize.ORIGINAL,
                        Optional.ofNullable(sound).orElse(Sound.AAC));
            } catch (IllegalArgumentException e) {
                throw new ParameterException(spec.commandLine(), e.getMessage(), e);
            }
        }
        if (hasChoices) {
            throw new ParameterException(
                    spec.commandLine(), "--video, --quality and --audio can't be used together with FFmpeg options.");
        }
        return new Settings.Options(options);
    }

    private int waitFor(Session session, Connection service, long number)
            throws ServiceException, InterruptedException {
        String run = runOf(service);
        Thread interrupted = new Thread(() -> session.sayProblem("Job " + number + " goes on in the background."));
        Runtime.getRuntime().addShutdownHook(interrupted);
        try {
            Instant lastAnswer = Instant.now();
            while (true) {
                try {
                    Answer.JobDetails details = service.ask(new Request.Details(run, number));
                    if (details.row().state().isFinished()) {
                        return sayEnd(session, details);
                    }
                    lastAnswer = Instant.now();
                } catch (ServiceException e) {
                    boolean isBusy = e.problem() == Problem.NO_ANSWER || e.problem() == Problem.TOO_SLOW;
                    if (!isBusy || Instant.now().isAfter(lastAnswer.plus(PATIENCE))) {
                        throw e;
                    }
                }
                Thread.sleep(PAUSE_MILLIS);
            }
        } catch (ServiceException e) {
            // Unknown: the next service is running already, or somebody has cleared the list.
            if (e.problem() == Problem.NOT_RUNNING || e.isFor(Refusal.UNKNOWN_JOB) && !run.equals(runOf(service))) {
                session.sayProblem("The service has ended before job " + number + " did. To see what became of it:"
                        + " metopsis service start, then metopsis status " + number
                        + ". Jobs that were waiting go on then.");
                return ExitCode.FAILED.number();
            }
            session.sayProblem("Job " + number + " may still be running.");
            throw e;
        } finally {
            Runtime.getRuntime().removeShutdownHook(interrupted);
        }
    }

    private static String runOf(Connection service) throws ServiceException {
        return service.ask(new Request.Jobs()).run();
    }

    private static int sayEnd(Session session, Answer.JobDetails details) {
        JobRow job = details.row();
        String text = "Job " + job.number() + " " + JobTexts.state(job.state()) + ": ";
        if (job.state() == JobStatus.COMPLETED) {
            session.say(text + details.output());
            return ExitCode.DONE.number();
        }
        session.sayProblem(text + job.reason().orElse(job.name()));
        return ExitCode.FAILED.number();
    }
}
