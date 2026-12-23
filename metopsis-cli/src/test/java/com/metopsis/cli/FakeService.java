package com.metopsis.cli;

import com.metopsis.cli.client.Connection;
import com.metopsis.cli.client.Problem;
import com.metopsis.cli.client.ServiceException;
import com.metopsis.cli.client.StartResult;
import com.metopsis.cli.protocol.Answer;
import com.metopsis.cli.protocol.Greeting;
import com.metopsis.cli.protocol.JobRow;
import com.metopsis.cli.protocol.JobStatus;
import com.metopsis.cli.protocol.MediaSummary;
import com.metopsis.cli.protocol.Picture;
import com.metopsis.cli.protocol.PictureSize;
import com.metopsis.cli.protocol.Quality;
import com.metopsis.cli.protocol.Refusal;
import com.metopsis.cli.protocol.Request;
import com.metopsis.cli.protocol.Settings;
import com.metopsis.cli.protocol.Sound;
import com.metopsis.cli.protocol.Writer;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/** Answers like the service, but does nothing. Tests set what it says and see what it was asked. */
public final class FakeService implements Connection {

    public static final String RUN = "run";

    public final List<Request<?>> requests = new ArrayList<>();
    public final List<JobRow> jobs = new ArrayList<>();
    public final List<String> errors = new ArrayList<>();
    public final Instant startedAt;

    public StartResult startResult = StartResult.WAS_RUNNING;
    public MediaSummary media = new MediaSummary(
            Optional.of(Duration.ofSeconds(1234)), Optional.of(new MediaSummary.Frame(1920, 1080, false)), 1, 0, 0,
            Optional.of(700_000_000L), Optional.of(".mkv"));
    public Settings settings =
            new Settings.Codecs(Picture.H264, Quality.NORMAL, PictureSize.ORIGINAL, Sound.AAC);
    public List<String> inputs = List.of("/films/holiday.mkv");
    /** Empty for only {@link #output}. */
    public List<String> outputs = List.of();
    public String output = "/films/holiday.mp4";
    public String run = RUN;
    public int kept;
    public Writer writer = new Writer.Nobody();
    public int interrupted;
    public Optional<String> damagedList = Optional.empty();
    public boolean isListSaved = true;
    public boolean isRunning = true;
    public boolean isSlowToEnd;
    private boolean isStopping;
    public boolean hasCrashed;
    public Optional<ServiceException> problem = Optional.empty();
    public Optional<Refusal> refusal = Optional.empty();
    public Optional<Refusal> refuseSubmit = Optional.empty();
    /** What a refused job would replace, if that isn't its output. */
    public Optional<String> existingFile = Optional.empty();

    public long numberOfNext;

    /** Happens once, for the next question about details. */
    public Optional<ServiceException> lateDetails = Optional.empty();

    /** The run of the service after {@link #lateDetails}. */
    public String runAfterProblem = RUN;

    public int checksUntilGone;

    public FakeService(Instant startedAt) {
        this.startedAt = startedAt;
    }

    public <T extends Request<?>> List<T> requests(Class<T> type) {
        return requests.stream().filter(type::isInstance).map(type::cast).toList();
    }

    @Override
    @SuppressWarnings("unchecked") // Each request names the type of its answer.
    public <A extends Answer> A ask(Request<A> request) throws ServiceException {
        requests.add(request);
        boolean isForAllVersions = request instanceof Request.State || request instanceof Request.StopService;
        if (problem.isPresent() && !(isForAllVersions && problem.get().problem() == Problem.OTHER_VERSION)) {
            throw problem.get();
        }
        if (!isRunning) {
            throw new ServiceException(Problem.NOT_RUNNING, "The service isn't running.");
        }
        if (request instanceof Request.Details && lateDetails.isPresent()) {
            ServiceException late = lateDetails.get();
            lateDetails = Optional.empty();
            run = runAfterProblem;
            throw late;
        }
        if (request instanceof Request.Submit && refuseSubmit.isPresent()) {
            throw new ServiceException(new Answer.Refused(refuseSubmit.get(), detailFor(request)));
        }
        boolean canBeRefused = !(request instanceof Request.Jobs) && !(request instanceof Request.State);
        if (canBeRefused && refusal.isPresent()) {
            Refusal reason = refusal.get();
            refusal = Optional.empty();
            throw new ServiceException(new Answer.Refused(reason, detailFor(request)));
        }
        return (A) answer(request);
    }

    private String detailFor(Request<?> request) {
        return existingFile.orElse(request instanceof Request.Submit(var job) ? job.output() : "holiday.mp4");
    }

    private Answer answer(Request<?> request) {
        return switch (request) {
            case Request.State() -> new Answer.ServiceState(isStopping, 1, 1, 1, 2, "9.1");
            case Request.StopService _ -> {
                isRunning = isSlowToEnd;
                isStopping = isSlowToEnd;
                yield new Answer.ServiceStopping(1);
            }
            case Request.Probe _ -> new Answer.Probed(media);
            case Request.FreeName(var _, String wanted, var _) ->
                    new Answer.Name("/films/" + Path.of(wanted).getFileName().toString().replace(".", "-2."));
            case Request.Submit(var job) -> new Answer.Added(
                    numberOfNext > 0 ? numberOfNext : jobs.size() + 1, job.output(),
                    outputs.isEmpty() ? List.of(job.output()) : outputs,
                    JobStatus.WAITING);
            case Request.Jobs() -> new Answer.JobList(
                    run, List.copyOf(jobs), List.of(), interrupted, damagedList, isListSaved);
            case Request.Details(String _, long number) -> new Answer.JobDetails(
                    jobs.stream().filter(job -> job.number() == number).findFirst().orElseThrow(),
                    inputs, output, outputs.isEmpty() ? List.of(output) : outputs, settings,
                    List.copyOf(errors), writer);
            case Request.StopJob _ -> new Answer.JobsStopping(1, 0, isListSaved);
            case Request.Clear() -> {
                int before = jobs.size();
                jobs.removeIf(job -> job.state().isFinished());
                yield new Answer.Cleared(before - jobs.size(), kept, isListSaved);
            }
            case Request.StopAll() -> new Answer.JobsStopping(1, 1, isListSaved);
        };
    }

    @Override
    public StartResult start() {
        isRunning = true;
        hasCrashed = false;
        return startResult;
    }

    @Override
    public Optional<Greeting> service() {
        return Optional.of(new Greeting("1", RUN, 4711, startedAt));
    }

    @Override
    public boolean isGone(Greeting service) {
        return !isRunning && checksUntilGone-- <= 0;
    }

    @Override
    public boolean hasCrashed() {
        return hasCrashed;
    }
}
