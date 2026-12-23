package com.metopsis.cli.menu;

import com.metopsis.cli.FakeService;
import com.metopsis.cli.protocol.Home;
import com.metopsis.cli.protocol.JobRow;
import com.metopsis.cli.protocol.JobStatus;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.stream.Collectors;

/** Uses the menu like a person with a keyboard, but without a terminal and with a clock that only tests move. */
final class MenuDriver {

    static final Instant NOON = Instant.parse("2026-05-04T12:00:00Z");

    final FakeService service = new FakeService(NOON.minus(Duration.ofHours(3)));
    final Menu menu;
    private Instant now = NOON;
    private int columns;
    private final List<Runnable> held = new ArrayList<>();

    /** While true, the service seems slow. */
    boolean holdAnswers;

    MenuDriver(Path home) {
        this(home, new Look(Symbols.RICH, true, true, false), 80, 24);
    }

    MenuDriver(Path home, Look look, int columns, int rows) {
        this.menu = new Menu(service, new Home(home), look, new TestClock(), this::execute);
        resize(columns, rows);
    }

    MenuDriver start() {
        menu.startService();
        return letAnswersCome();
    }

    void resize(int newColumns, int newRows) {
        columns = newColumns;
        menu.resize(newColumns, newRows);
    }

    /** A second passes. */
    MenuDriver pass() {
        return pass(Duration.ofSeconds(1));
    }

    MenuDriver pass(Duration time) {
        now = now.plus(time);
        return letAnswersCome();
    }

    /** Only the oldest one that is held back. */
    void letOneAnswerCome() {
        held.removeFirst().run();
        menu.tick();
    }

    /** An answer can lead to the next question. */
    private MenuDriver letAnswersCome() {
        do {
            if (!holdAnswers) {
                held.forEach(Runnable::run);
                held.clear();
            }
            menu.tick();
        } while (menu.isBusy() && held.isEmpty());
        return this;
    }

    private void execute(Runnable task) {
        if (holdAnswers) {
            held.add(task);
        } else {
            task.run();
        }
    }

    MenuDriver press(Key... keys) {
        for (Key key : keys) {
            menu.onKey(key);
            letAnswersCome();
        }
        return this;
    }

    MenuDriver type(String text) {
        text.codePoints().forEach(c -> press(new Key.Typed(Character.toString(c))));
        return this;
    }

    /** What a person sees. */
    String screen() {
        return menu.draw().stream()
                .map(line -> line.render(menu.look(), columns, OptionalInt.empty()).toString().stripTrailing())
                .collect(Collectors.joining("\n", "", "\n"));
    }

    void addJob(JobStatus state, String name, double part) {
        boolean hasStarted = state != JobStatus.WAITING && state != JobStatus.CANCELLED;
        Duration length = Duration.ofMinutes(10);
        Optional<Instant> started = Optional.of(NOON.minusSeconds(95)).filter(_ -> hasStarted);
        service.jobs.add(new JobRow(
                service.jobs.size() + 1, name, state, Optional.of(length),
                hasStarted ? Optional.of(Duration.ofSeconds((long) (part * length.toSeconds()))) : Optional.empty(),
                hasStarted ? Optional.of(4.0) : Optional.empty(),
                hasStarted ? Optional.of(12_300_000L) : Optional.empty(),
                started,
                state.isFinished() ? Optional.of(NOON.minusSeconds(5)) : Optional.empty(),
                state == JobStatus.FAILED
                        ? Optional.of("The input is damaged or not a media file") : Optional.empty()));
    }

    void change(int index, JobStatus state) {
        JobRow job = service.jobs.get(index);
        service.jobs.set(index, new JobRow(
                job.number(), job.name(), state, job.length(), job.time(), job.speed(), job.sizeBytes(),
                job.startedAt(), state.isFinished() ? Optional.of(now) : Optional.empty(), job.reason()));
    }

    void addOneOfEach() {
        addJob(JobStatus.COMPLETED, "intro.mov", 1);
        addJob(JobStatus.FAILED, "broken.avi", 0);
        addJob(JobStatus.STOPPED, "too long.mkv", 0.4);
        addJob(JobStatus.ABORTED, "hung.mkv", 0.4);
        addJob(JobStatus.CANCELLED, "never.mkv", 0);
        addJob(JobStatus.RUNNING, "holiday.mkv", 0.42);
        addJob(JobStatus.STOPPING, "concert.mkv", 0.8);
        addJob(JobStatus.WAITING, "interview.wav", 0);
    }

    private final class TestClock extends Clock {
        @Override
        public ZoneId getZone() {
            return ZoneOffset.UTC;
        }

        @Override
        public Clock withZone(ZoneId zone) {
            throw new UnsupportedOperationException();
        }

        @Override
        public Instant instant() {
            return now;
        }
    }
}
