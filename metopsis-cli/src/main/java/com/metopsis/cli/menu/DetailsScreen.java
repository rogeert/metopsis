package com.metopsis.cli.menu;

import com.metopsis.cli.protocol.Answer;
import com.metopsis.cli.protocol.JobRow;
import com.metopsis.cli.protocol.JobStatus;
import com.metopsis.cli.protocol.Locations;
import com.metopsis.cli.protocol.Refusal;
import com.metopsis.cli.protocol.Request;
import com.metopsis.cli.protocol.Settings;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.OptionalLong;
import java.util.stream.Stream;

/** Everything about one job. */
final class DetailsScreen implements Screen {

    private static final int LABEL_WIDTH = 11;

    /** The gap before the bar, and the percentage behind it. */
    private static final int BESIDE_BAR = 20;
    private static final int MOST_ERRORS = 5;

    private final Menu menu;
    private final JobLines jobLines;
    private final long number;
    private final Screen previous;
    private final SpeedCurve speeds = new SpeedCurve();
    private Optional<Answer.JobDetails> details = Optional.empty();
    private OptionalLong inputSize = OptionalLong.empty();
    private OptionalLong outputSize = OptionalLong.empty();
    private boolean hasAskedForSizes;
    private boolean isGone;

    DetailsScreen(Menu menu, long number, Screen previous) {
        this.menu = menu;
        this.jobLines = new JobLines(menu);
        this.number = number;
        this.previous = previous;
        load();
    }

    private void load() {
        menu.ask(new Request.Details(menu.run(), number), this::onDetails, problem -> {
            isGone = problem.isFor(Refusal.UNKNOWN_JOB);
            if (!isGone) {
                menu.sayProblem(problem.getMessage());
            }
        });
    }

    private void onDetails(Answer.JobDetails news) {
        details = Optional.of(news);
        JobRow job = news.row();
        if (job.state() == JobStatus.RUNNING) {
            job.time().ifPresent(time -> speeds.add(menu.now().toInstant(), time));
        }
        if (job.state() == JobStatus.COMPLETED && !hasAskedForSizes) {
            hasAskedForSizes = true;
            menu.run(
                    () -> sizeOf(news.inputs()),
                    size -> inputSize = size,
                    problem -> menu.sayProblem(problem.getMessage()));
            menu.run(
                    () -> sizeOf(news.outputs()),
                    size -> outputSize = size,
                    problem -> menu.sayProblem(problem.getMessage()));
        }
    }

    /** All together; empty if one is an address or can't be read. */
    private static OptionalLong sizeOf(List<String> files) {
        long sum = 0;
        for (String file : files) {
            OptionalLong size = Locations.isAddress(file) ? OptionalLong.empty() : sizeOf(file);
            if (size.isEmpty()) {
                return size;
            }
            sum += size.getAsLong();
        }
        return OptionalLong.of(sum);
    }

    /** Of a file, or of all files in a folder. */
    private static OptionalLong sizeOf(String file) {
        try (Stream<Path> files = Files.walk(Path.of(file))) {
            return OptionalLong.of(files.filter(Files::isRegularFile).mapToLong(DetailsScreen::bytesIn).sum());
        } catch (IOException | UncheckedIOException e) {
            return OptionalLong.empty();
        }
    }

    @Override
    public void onJobs() {
        load();
    }

    private static long bytesIn(Path file) {
        try {
            return Files.size(file);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    @Override
    public Page draw() {
        List<Line> body = new ArrayList<>();
        body.add(Line.empty());
        if (isGone) {
            body.add(Line.of(Ink.STRONG, "   This job isn't in the list any more: many newer ones have ended."));
        } else {
            details.ifPresent(known -> addTo(body, known));
        }
        return new Page(Line.of(Ink.DIM, "Job " + number), body, Line.empty(), hints());
    }

    private Optional<JobRow> job() {
        return isGone ? Optional.empty() : details.map(Answer.JobDetails::row);
    }

    private void addTo(List<Line> body, Answer.JobDetails known) {
        JobRow job = known.row();
        int room = menu.width() - LABEL_WIDTH - 4;
        body.add(Line.of(Ink.STRONG, "   " + Texts.shorten(job.name(), menu.width() - 4)));
        body.add(Line.empty());
        switch (job.state()) {
            case RUNNING -> addProgress(body, job);
            case FAILED -> addErrors(
                    body,
                    "It failed" + job.finishedAt().map(end -> " " + jobLines.at(end)).orElse("")
                            + (known.errors().isEmpty() ? ":" : ". FFmpeg says:"),
                    known.errors());
            case COMPLETED -> addCompleted(body, job, known.errors());
            case INTERRUPTED -> addInterrupted(body, job, known);
            default -> body.add(Line.of(Ink.PLAIN, "   ")
                    .addAll(jobLines.state(job))
                    .add(Ink.DIM, ended(job, known.settings())));
        }
        body.add(Line.empty());
        body.add(fact("From", nameOfAll(known.inputs(), room)));
        body.add(fact("To", nameOfAll(known.outputs(), room)));
        body.add(fact("Settings", Texts.shorten(Choices.describe(known.settings()), room)));
    }

    /** The first one, and how many more. */
    private static String nameOfAll(List<String> files, int room) {
        String more = files.size() == 1 ? "" : " and " + (files.size() - 1) + " more";
        return Texts.shorten(files.getFirst(), room - more.length()) + more;
    }

    private String when(JobRow job) {
        return job.finishedAt().map(jobLines::when).orElse("");
    }

    private String ended(JobRow job, Settings settings) {
        boolean makesPictures = settings instanceof Settings.OnePicture || settings instanceof Settings.Pictures;
        String result = settings instanceof Settings.Streaming ? "folder" : "file";
        return switch (job.state()) {
            case WAITING -> "It starts when a running job has ended.";
            case STOPPED -> when(job) + ", after " + jobLines.took(job)
                    + (makesPictures ? ". Pictures are missing." : ". The " + result + " ends early, but plays.");
            case ABORTED -> when(job) + (makesPictures ? ". Pictures are missing or damaged."
                    : ". FFmpeg did not finish the " + result + "; it may not play.");
            case CANCELLED -> "before it started. Nothing was written.";
            default -> "";
        };
    }

    private void addProgress(List<Line> body, JobRow job) {
        body.add(Line.of(Ink.PLAIN, "   ").addAll(jobLines.progress(withoutTimeLeft(job), menu.width() - BESIDE_BAR)));
        body.add(Line.empty());
        String position = Texts.position(job.time().orElse(Duration.ZERO));
        job.length().ifPresent(length -> body.add(
                fact("Time left", job.timeLeft().map(left -> "about " + Texts.duration(left)).orElse("not known yet"))
                        .add(Ink.DIM, "     " + position + " of " + Texts.position(length))));
        String speed = job.speed().map(value -> String.format(Locale.ROOT, "%.1f times playing speed", value))
                .orElse("not known yet");
        body.add(fact("Speed", speed).add(Ink.RUNNING, "   " + speeds.draw(menu.look().symbols())));
        job.sizeBytes().ifPresent(size -> body.add(fact("Written", Texts.size(size))));
    }

    /** It has a line of its own here. */
    private static JobRow withoutTimeLeft(JobRow job) {
        return new JobRow(
                job.number(), job.name(), job.state(), job.length(), job.time(), Optional.empty(), job.sizeBytes(),
                job.startedAt(), job.finishedAt(), job.reason());
    }

    private void addCompleted(List<Line> body, JobRow job, List<String> errors) {
        String ending = when(job) + ", took " + jobLines.took(job) + (errors.isEmpty() ? "" : ". FFmpeg reported:");
        body.add(Line.of(Ink.PLAIN, "   ").addAll(jobLines.state(job)).add(Ink.DIM, ending));
        addMessages(body, errors);
        if (outputSize.isPresent()) {
            String before = inputSize.isPresent() ? Texts.size(inputSize.getAsLong()) + " before, " : "";
            body.add(Line.empty());
            body.add(fact("Size", before + Texts.size(outputSize.getAsLong()) + (before.isEmpty() ? "" : " now")));
        }
    }

    private void addInterrupted(List<Line> body, JobRow job, Answer.JobDetails known) {
        boolean isFolder = known.settings() instanceof Settings.Streaming;
        String text = Texts.interruption(known.writer(), isFolder);
        body.add(Line.of(Ink.PLAIN, "   ").addAll(jobLines.state(job)));
        Texts.wrap(text, menu.width() - 6).forEach(line -> body.add(Line.of(Ink.PLAIN, "     " + line)));
        job.startedAt().ifPresent(start -> {
            body.add(Line.empty());
            body.add(fact("Started", Texts.day(start, menu.now()) + " at " + Texts.time(start, menu.zone())));
        });
    }

    private void addErrors(List<Line> body, String title, List<String> errors) {
        body.add(Line.of(Ink.FAILED, "   " + menu.look().symbols().failed() + " " + title));
        addMessages(body, errors.isEmpty() ? List.of(job().flatMap(JobRow::reason).orElse("")) : errors);
    }

    /** The last ones tell the most. */
    private void addMessages(List<Line> body, List<String> errors) {
        errors.stream()
                .skip(Math.max(0, errors.size() - MOST_ERRORS))
                .forEach(error -> body.add(Line.of(Ink.PLAIN, "     " + Texts.shorten(error, menu.width() - 6))));
    }

    private static Line fact(String label, String value) {
        return Line.of(Ink.DIM, "   " + Texts.fit(label, LABEL_WIDTH)).add(Ink.PLAIN, value);
    }

    private List<Hint> hints() {
        List<Hint> hints = new ArrayList<>();
        job().filter(JobLines::canStop).ifPresent(_ -> hints.add(new Hint("S", "stop")));
        job().filter(JobLines::canRunAgain).ifPresent(_ -> hints.add(new Hint("R", "run again")));
        hints.add(Hint.BACK);
        return hints;
    }

    @Override
    public void onKey(Key key) {
        if (key == Key.Special.ESCAPE) {
            menu.show(previous);
        } else if (key.isLetter('s')) {
            job().filter(JobLines::canStop).ifPresent(jobLines::askToStop);
        } else if (key.isLetter('r')) {
            job().filter(JobLines::canRunAgain).ifPresent(_ -> new NewJobs(menu).again(number));
        }
    }
}
