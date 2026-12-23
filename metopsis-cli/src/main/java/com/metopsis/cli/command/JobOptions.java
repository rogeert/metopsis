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
import com.metopsis.cli.protocol.MediaSummary;
import com.metopsis.cli.protocol.NewJob;
import com.metopsis.cli.protocol.Refusal;
import com.metopsis.cli.protocol.Request;
import com.metopsis.cli.protocol.Settings;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Supplier;
import picocli.CommandLine.Model.CommandSpec;
import picocli.CommandLine.Option;
import picocli.CommandLine.ParameterException;
import picocli.CommandLine.Spec;

/** What all commands that add a job have in common. */
final class JobOptions {

    static final String GRAPHICS_CARD = "--graphics-card";
    static final String GRAPHICS_CARD_TEXT =
            "Encodes on an NVIDIA graphics card: much faster, larger file. Fails without one.";

    private static final long PAUSE_MILLIS = 300;

    /** On a busy computer, a single answer can come late although the job goes on. */
    private static final Duration PATIENCE = Duration.ofSeconds(30);

    @Spec(Spec.Target.MIXEE)
    private CommandSpec command;

    @Option(names = "--replace", description = "Replaces output files that exist.")
    private boolean replace;

    @Option(names = "--wait", description = "Waits until the job has ended. Ctrl+C ends only the waiting.")
    private boolean wait;

    /** Turns what was typed into settings. Those that contradict each other are wrong usage. */
    Settings settings(Supplier<Settings> typed) {
        try {
            return typed.get();
        } catch (IllegalArgumentException e) {
            throw new ParameterException(command.commandLine(), e.getMessage(), e);
        }
    }

    static EncodeOn encodeOn(boolean graphicsCard) {
        return graphicsCard ? EncodeOn.GRAPHICS_CARD : EncodeOn.PROCESSOR;
    }

    /** Adds the job, and waits for its end if that was asked for. */
    int add(Session session, List<String> inputs, String output, Settings settings)
            throws ServiceException, InterruptedException {
        List<String> sources = inputs.stream().map(this::fullPath).toList();
        String target = fullPath(output);
        Connection service = session.started();
        List<MediaSummary> media = new ArrayList<>();
        for (String source : sources) {
            try {
                media.add(service.ask(new Request.Probe(source)).media());
            } catch (ServiceException e) {
                if (sources.size() > 1 && e.isFor(Refusal.UNREADABLE_INPUT)) {
                    session.sayProblem(Locations.nameOf(source) + ": " + e.getMessage());
                    return ExitCode.FAILED.number();
                }
                throw e;
            }
        }
        NewJob job = new NewJob(
                sources, target, replace ? IfTaken.REPLACE : IfTaken.REFUSE, settings,
                LengthOptions.lengthOfResult(settings, media));
        Answer.Added added;
        try {
            added = service.ask(new Request.Submit(job));
        } catch (ServiceException e) {
            if (e.isFor(Refusal.OUTPUT_EXISTS)) {
                session.sayProblem(e.getMessage() + " Choose another name, or add --replace.");
                return ExitCode.FAILED.number();
            }
            if (e.isAboutGraphicsCard()) {
                session.sayProblem(
                        e.getMessage() + " Leave out " + GRAPHICS_CARD + " to use the processor.");
                if (!e.detail().isBlank()) {
                    session.sayProblem("FFmpeg said: " + e.detail());
                }
                return ExitCode.FAILED.number();
            }
            throw e;
        }
        sayWhatIsLeftOut(session, settings, media);
        String name = Locations.firstAndMore(Locations.nameOf(sources.getFirst()), sources.size());
        String effect = added.state() == JobStatus.WAITING ? " is waiting: " : " started: ";
        session.say("Job " + added.number() + effect + name);
        if (added.outputs().size() > 1 && !wait) {
            session.say("It makes "
                    + Locations.firstAndMore(added.outputs().getFirst(), added.outputs().size()) + ".");
        }
        return wait ? waitFor(session, service, added.number()) : ExitCode.DONE.number();
    }

    private static void sayWhatIsLeftOut(Session session, Settings settings, List<MediaSummary> media) {
        int unsupported = media.stream().mapToInt(MediaSummary::unsupportedSubtitles).sum();
        if (settings instanceof Settings.Streaming && unsupported > 0) {
            session.say("Subtitle tracks left out, because streaming can't have their format: " + unsupported);
        }
        if (settings.losesSubtitles() && media.stream().anyMatch(film -> film.subtitleTracks() > 0)) {
            session.say("Subtitles are left out.");
        }
    }

    /** The service runs in another folder. */
    private String fullPath(String location) {
        try {
            return Locations.isAddress(location) ? location : Path.of(location).toAbsolutePath().toString();
        } catch (InvalidPathException e) {
            throw new ParameterException(command.commandLine(), "This can't be a file: " + location, e);
        }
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
            session.say(text + Locations.firstAndMore(details.outputs().getFirst(), details.outputs().size()));
            return ExitCode.DONE.number();
        }
        session.sayProblem(text + job.reason().orElse(job.name()));
        return ExitCode.FAILED.number();
    }
}
