package com.metopsis.cli.menu;

import com.metopsis.cli.client.Connection;
import com.metopsis.cli.client.Problem;
import com.metopsis.cli.client.ServiceException;
import com.metopsis.cli.client.StartResult;
import com.metopsis.cli.protocol.Answer;
import com.metopsis.cli.protocol.Greeting;
import com.metopsis.cli.protocol.Home;
import com.metopsis.cli.protocol.JobRow;
import com.metopsis.cli.protocol.JobStatus;
import com.metopsis.cli.protocol.Locations;
import com.metopsis.cli.protocol.Request;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.Executor;
import java.util.function.Consumer;
import java.util.stream.Collectors;

/** The menu without its terminal: it takes keys and gives lines. Only one thread may use it. */
final class Menu {

    private static final String TITLE = "Metopsis";

    /** Between two hints. */
    private static final String GAP = "  ";

    private static final Answer.JobList NO_JOBS =
            new Answer.JobList("", List.of(), List.of(), 0, Optional.empty(), true);

    private static final int MIN_COLUMNS = 50;
    private static final int MAX_COLUMNS = 110;
    private static final int MIN_ROWS = 14;

    private static final int LINES_ABOVE = 2;
    private static final int LINES_BELOW = 3;

    private static final Duration ASK_AGAIN = Duration.ofSeconds(1);

    /** A service that ends and stays silent for so long hangs. */
    private static final Duration END_LIMIT = Duration.ofSeconds(40);

    private static final Duration MESSAGE_TIME = Duration.ofSeconds(5);

    /** The part of the way to the newest value that a bar moves in one frame. */
    private static final double SMOOTHNESS = 0.2;

    private final Connection connection;
    private final Home home;
    private final Look look;
    private final Clock clock;
    private final Background background;
    private final Map<Long, Double> shownPercents = new HashMap<>();

    private int columns = MIN_COLUMNS;
    private int rows = MIN_ROWS;
    private long frame;

    private Screen screen = new StartScreen(this);
    private Optional<Question> question = Optional.empty();
    private List<Line> message = List.of(Line.empty());
    private Instant messageEnds = Instant.MIN;

    private Answer.JobList jobs = NO_JOBS;

    /** What was found when this menu started the service, until a key is pressed. */
    private Optional<Line> finding = Optional.empty();
    private boolean hasStartedService;
    private boolean isWatching;
    private boolean isAsking;

    /** What follows when the service has ended; empty unless it was asked to. */
    private Optional<Runnable> afterEnd = Optional.empty();

    private Instant lastSignOfEnding = Instant.MIN;

    private Instant lastAsked = Instant.MIN;
    private boolean isClosed;

    /** The background tasks run on the executor. */
    Menu(Connection connection, Home home, Look look, Clock clock, Executor executor) {
        this.connection = connection;
        this.home = home;
        this.look = look;
        this.clock = clock;
        this.background = new Background(executor);
    }

    // What the screens may know.

    Look look() {
        return look;
    }

    Home home() {
        return home;
    }

    /** Which process the service is; empty if that isn't known. */
    Optional<Greeting> service() {
        return connection.service();
    }

    long frame() {
        return frame;
    }

    ZoneId zone() {
        return clock.getZone();
    }

    ZonedDateTime now() {
        return ZonedDateTime.now(clock);
    }

    /** The width for the lines of a screen. */
    int width() {
        return Math.min(columns, MAX_COLUMNS);
    }

    /** How many lines a screen has for itself. */
    int bodyRows() {
        return rows - LINES_ABOVE - LINES_BELOW;
    }

    List<JobRow> jobs() {
        return jobs.jobs();
    }

    /** The run of the service that the numbers of the jobs belong to. */
    String run() {
        return jobs.run();
    }

    List<String> unfinishedFiles() {
        return jobs.unfinishedFiles();
    }

    Optional<JobRow> job(long number) {
        return jobs().stream().filter(job -> job.number() == number).findFirst();
    }

    /** What a bar shows now. It moves smoothly towards the last known value. */
    double shownPercent(JobRow job) {
        return shownPercents.getOrDefault(job.number(), job.percent().orElse(0.0));
    }

    Screen screen() {
        return screen;
    }

    boolean isShowing(Screen other) {
        return screen == other;
    }

    boolean isBusy() {
        return background.isBusy();
    }

    // What the screens may do.

    void show(Screen next) {
        screen = next;
        question = Optional.empty();
    }

    void showHome(long selectedJob) {
        show(new HomeScreen(this, selectedJob));
        refresh();
    }

    void showHome() {
        show(new HomeScreen(this));
        refresh();
    }

    void say(Line text) {
        say(List.of(text));
    }

    private void say(List<Line> lines) {
        message = lines;
        messageEnds = clock.instant().plus(MESSAGE_TIME);
    }

    void sayProblem(String text) {
        int room = width() - 4;
        List<String> lines = Texts.wrap(text, room);
        List<Line> shown = new ArrayList<>();
        shown.add(Line.of(Ink.FAILED, " " + look.symbols().failed() + " " + lines.getFirst()));
        if (lines.size() > 1) {
            String rest = String.join(" ", lines.subList(1, lines.size()));
            shown.add(Line.of(Ink.FAILED, "   " + Texts.shorten(rest, room)));
        }
        say(shown);
    }

    void ask(Question next) {
        question = Optional.of(next);
    }

    /** Asks the service. Problems that every screen has in common get a screen of their own. */
    <A extends Answer> void ask(Request<A> request, Consumer<A> answered) {
        ask(request, answered, problem -> sayProblem(problem.getMessage()));
    }

    /** Asks the service, with an own way to handle a refusal. */
    <A extends Answer> void ask(Request<A> request, Consumer<A> answered, Consumer<ServiceException> refused) {
        run(() -> connection.ask(request), answered, refused);
    }

    /** Asks for something that the screen can do without. If there is no answer, nothing happens. */
    <A extends Answer> void askIfPossible(Request<A> request, Consumer<A> answered) {
        background.run(() -> connection.ask(request), answered, _ -> { });
    }

    /** Finds out what an input is. */
    void probe(String location, Consumer<Picked> done, Consumer<ServiceException> refused) {
        run(() -> Picked.of(location, connection.ask(new Request.Probe(location)).media()), done, refused);
    }

    /** Does something slow beside the menu. */
    <T> void run(Background.Task<T> task, Consumer<T> done, Consumer<ServiceException> refused) {
        background.run(task, done, problem -> {
            if (problem.problem() == Problem.REFUSED || problem.problem() == Problem.TOO_SLOW) {
                refused.accept(problem);
            } else {
                onLost(problem);
            }
        });
    }

    /** Asks for the list of jobs at once instead of in a moment. */
    void refresh() {
        lastAsked = Instant.MIN;
    }

    void startService() {
        show(new StartScreen(this));
        background.run(connection::start, this::onStarted, this::onLost);
    }

    private void onStarted(StartResult result) {
        isWatching = true;
        jobs = NO_JOBS;
        hasStartedService = result == StartResult.STARTED;
        shownPercents.clear();
        showHome();
    }

    /** Stops the service with all jobs. When its last file is finished, something else follows. */
    void stopService(Runnable next) {
        background.run(() -> connection.ask(new Request.StopService(true)), stopping -> {
            isWatching = false;
            lastSignOfEnding = clock.instant();
            afterEnd = Optional.of(next);
            show(new EndScreen(this, stopping.jobs()));
        }, problem -> {
            if (problem.problem() == Problem.NOT_RUNNING) {
                isWatching = false;
                next.run();
            } else {
                onLost(problem);
            }
        });
    }

    /** Asks until the service has ended. It may hang up in the middle of an answer then. */
    private void askWhetherEnded() {
        background.run(() -> connection.ask(new Request.State()), state -> {
            isAsking = false;
            if (state.stopping()) {
                lastSignOfEnding = clock.instant();
                return;
            }
            // Somebody has started the next one already.
            onEnded();
        }, problem -> {
            isAsking = false;
            if (problem.problem() != Problem.NO_ANSWER) {
                onEnded();
            } else if (clock.instant().isAfter(lastSignOfEnding.plus(END_LIMIT))) {
                afterEnd = Optional.empty();
                onLost(problem);
            }
        });
    }

    private void onEnded() {
        Runnable next = afterEnd.orElseThrow();
        afterEnd = Optional.empty();
        next.run();
    }

    private void onLost(ServiceException problem) {
        boolean isKnown = !isWatching && problem.problem() == Problem.NOT_RUNNING;
        if (isKnown || problem.problem() == Problem.TOO_SLOW) {
            return;
        }
        isWatching = false;
        if (problem.problem() != Problem.NOT_RUNNING) {
            show(ChoiceScreen.problem(this, problem));
        } else if (connection.hasCrashed()) {
            show(ChoiceScreen.crashed(this));
        } else {
            show(ChoiceScreen.stopped(this));
        }
    }

    void close() {
        isClosed = true;
    }

    boolean isClosed() {
        return isClosed;
    }

    /** How many jobs go on after the menu is closed. */
    long unfinishedJobs() {
        return isWatching ? jobs().stream().filter(job -> !job.state().isFinished()).count() : 0;
    }

    // What the terminal does.

    void onKey(Key key) {
        finding = Optional.empty();
        if (key == Key.Special.INTERRUPT) {
            close();
        } else if (question.isPresent()) {
            if (key.isLetter('y')) {
                Runnable action = question.get().action();
                question = Optional.empty();
                action.run();
            } else if (key.isLetter('n') || key == Key.Special.ESCAPE) {
                question = Optional.empty();
            }
        } else {
            screen.onKey(key);
        }
    }

    /** Lets time pass: takes results, asks for news and moves the bars. */
    void tick() {
        background.deliver();
        Instant now = clock.instant();
        boolean isTime = lastAsked == Instant.MIN || !now.isBefore(lastAsked.plus(ASK_AGAIN));
        if (afterEnd.isPresent() && !isAsking && isTime) {
            isAsking = true;
            lastAsked = now;
            askWhetherEnded();
        } else if (isWatching && !isAsking && isTime) {
            isAsking = true;
            lastAsked = now;
            background.run(() -> connection.ask(new Request.Jobs()), this::onJobs, problem -> {
                isAsking = false;
                onLost(problem);
            });
        }
        if (look.moving() && isAnythingRunning()) {
            frame++;
        }
        jobs().forEach(this::moveBar);
        question.filter(open -> !open.isOpen().getAsBoolean()).ifPresent(_ -> question = Optional.empty());
    }

    private boolean isAnythingRunning() {
        return background.isBusy() || jobs().stream().anyMatch(Menu::isActive) || !(screen instanceof HomeScreen);
    }

    static boolean isActive(JobRow job) {
        return job.state() == JobStatus.RUNNING || job.state() == JobStatus.STOPPING;
    }

    private void moveBar(JobRow job) {
        job.percent().ifPresent(target -> shownPercents.merge(
                job.number(), target, (shown, _) -> look.moving() ? shown + (target - shown) * SMOOTHNESS : target));
    }

    private void onJobs(Answer.JobList news) {
        isAsking = false;
        if (!isWatching) {
            return;
        }
        Map<Long, JobRow> before = jobs().stream().collect(Collectors.toMap(JobRow::number, job -> job));
        if (hasStartedService) {
            hasStartedService = false;
            finding = findingIn(news);
        }
        boolean isSameRun = news.run().equals(jobs.run());
        jobs = news;
        shownPercents.keySet().removeIf(number -> job(number).isEmpty());
        if (isSameRun) {
            news.jobs().stream()
                    .filter(job -> job.state().isFinished())
                    .filter(job -> before.containsKey(job.number()))
                    .filter(job -> !before.get(job.number()).state().isFinished())
                    .forEach(job -> say(new JobLines(this).ending(job)));
        }
        screen.onJobs();
    }

    private Optional<Line> findingIn(Answer.JobList list) {
        if (list.damagedList().isPresent()) {
            return Optional.of(warning("The saved list was damaged and starts empty. Kept: "
                    + Locations.nameOf(list.damagedList().get())));
        }
        return switch (list.interrupted()) {
            case 0 -> Optional.empty();
            case 1 -> Optional.of(warning(
                    "The service ended unexpectedly. 1 job was interrupted: choose it and press R."));
            default -> Optional.of(warning("The service ended unexpectedly. " + list.interrupted()
                    + " jobs were interrupted: choose one, press R."));
        };
    }

    private Line warning(String text) {
        return Line.of(Ink.WAITING, " " + Texts.shorten(text, width() - 2));
    }

    void resize(int newColumns, int newRows) {
        columns = newColumns;
        rows = newRows;
    }

    /** Everything on the screen, from the first line to the last. */
    List<Line> draw() {
        if (columns < MIN_COLUMNS || rows < MIN_ROWS) {
            return List.of(
                    Line.of(Ink.STRONG, "Please make this window larger."), Line.of(Ink.PLAIN, "The jobs go on."));
        }
        Page page = screen.draw();
        List<Line> lines = new ArrayList<>();
        lines.add(header(page.corner()));
        lines.add(rule());
        lines.addAll(fitting(page.body()));
        while (lines.size() < rows - LINES_BELOW) {
            lines.add(Line.empty());
        }
        List<Line> below = question.map(open -> List.of(Line.of(Ink.WAITING, " " + open.text())))
                .orElseGet(() -> messageOf(page));
        // A second line covers the last one of the screen for a moment.
        lines = new ArrayList<>(lines.subList(0, lines.size() + 1 - below.size()));
        lines.addAll(below);
        lines.add(rule());
        lines.add(keys(question.map(open -> List.of(new Hint("Y", open.yes()), new Hint("N", open.no())))
                .orElse(page.hints())));
        return lines;
    }

    /** Without empty lines at first, if there are too many lines. */
    private List<Line> fitting(List<Line> body) {
        List<Line> lines = new ArrayList<>(body);
        for (int i = 0; i < lines.size() && lines.size() > bodyRows();) {
            if (lines.get(i).width() == 0) {
                lines.remove(i);
            } else {
                i++;
            }
        }
        return lines.subList(0, Math.min(lines.size(), bodyRows()));
    }

    private List<Line> messageOf(Page page) {
        if (clock.instant().isBefore(messageEnds)) {
            return message;
        }
        if (!jobs.isSaved()) {
            return List.of(warning("The list can't be saved, so no job starts. The disk may be full."));
        }
        return List.of(finding.orElse(page.message()));
    }

    private Line header(Line corner) {
        Symbols symbols = look.symbols();
        boolean isRunning = isBusyWithJobs();
        Line line = Line.of(Ink.PLAIN, " ")
                .add(isRunning ? Ink.RUNNING : Ink.STOPPED, isRunning ? symbols.spinner(frame) : symbols.idle())
                .add(Ink.STRONG, " " + TITLE);
        int gap = width() - 1 - line.width() - corner.width();
        return line.add(Ink.PLAIN, " ".repeat(Math.max(1, gap))).addAll(corner);
    }

    private boolean isBusyWithJobs() {
        return isWatching && jobs().stream().anyMatch(Menu::isActive);
    }

    private Line rule() {
        return Line.of(Ink.LINE, " " + look.symbols().rule().repeat(width() - 2));
    }

    /** As many as fit. The most important ones come first. */
    private Line keys(List<Hint> hints) {
        Line line = Line.of(Ink.PLAIN, " ");
        for (Hint hint : hints) {
            Line next = Line.of(Ink.KEY, " " + hint.key() + " ").add(Ink.DIM, " " + hint.effect() + GAP);
            // Not into the last column, where some terminals begin a new line.
            if (line.width() + next.width() - GAP.length() < width()) {
                line.addAll(next);
            }
        }
        return line;
    }
}
