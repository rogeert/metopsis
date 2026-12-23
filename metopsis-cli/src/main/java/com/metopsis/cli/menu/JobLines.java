package com.metopsis.cli.menu;

import com.metopsis.cli.protocol.JobRow;
import com.metopsis.cli.protocol.Request;
import com.metopsis.engine.JobState;
import java.time.Duration;
import java.time.Instant;
import java.util.List;

/** Shows jobs as lines. */
final class JobLines {

    /** The widths of a line of 80 columns. Wider ones give half of the rest to the name and half to the bar. */
    private static final int USUAL_WIDTH = 80;
    private static final int NAME_WIDTH = 20;
    private static final int BAR_WIDTH = 26;
    private static final int SHORTEST_NAME = 12;
    private static final int SHORTEST_BAR = 6;
    private static final int STATE_WIDTH = 13;

    /** Number, gaps, percentage and the time left. */
    private static final int OTHER_WIDTH = USUAL_WIDTH - NAME_WIDTH - BAR_WIDTH;

    private final Menu menu;

    JobLines(Menu menu) {
        this.menu = menu;
    }

    private Symbols symbols() {
        return menu.look().symbols();
    }

    private int nameWidth() {
        int extra = menu.width() - USUAL_WIDTH;
        return extra >= 0
                ? NAME_WIDTH + extra / 2
                : Math.max(SHORTEST_NAME, NAME_WIDTH + Math.min(0, extra + BAR_WIDTH - SHORTEST_BAR));
    }

    private int barWidth() {
        return Math.max(SHORTEST_BAR, menu.width() - OTHER_WIDTH - nameWidth());
    }

    /** How many jobs there are in each state, for the corner. */
    Line counts() {
        List<JobRow> jobs = menu.jobs();
        long running = jobs.stream().filter(Menu::isActive).count();
        long waiting = jobs.stream().filter(job -> job.state() == JobState.QUEUED).count();
        long done = jobs.stream().filter(job -> job.state() == JobState.COMPLETED).count();
        long failed = jobs.stream().filter(job -> job.state() == JobState.FAILED).count();
        Line line = Line.of(Ink.RUNNING, symbols().running() + " " + running + " running")
                .add(Ink.WAITING, "   " + symbols().waiting() + " " + waiting + " waiting")
                .add(Ink.DONE, "   " + symbols().done() + " " + done + " done");
        return failed == 0 ? line : line.add(Ink.FAILED, "   " + symbols().failed() + " " + failed + " failed");
    }

    Line row(JobRow job) {
        Line line = Line.of(Ink.DIM, String.format(" %3d  ", job.number()))
                .add(Ink.STRONG, Texts.fit(job.name(), nameWidth()))
                .add(Ink.PLAIN, "  ");
        int rest = menu.width() - line.width() - STATE_WIDTH;
        return switch (job.state()) {
            case RUNNING -> line.addAll(progress(job, barWidth()));
            case STOPPING -> line.addAll(finishing());
            case QUEUED -> line.addAll(state(job)).add(Ink.DIM, isNext(job) ? "next" : "");
            default -> line.addAll(state(job)).add(Ink.DIM, Texts.shorten(ended(job), rest));
        };
    }

    private boolean isNext(JobRow job) {
        return menu.jobs().stream()
                .filter(other -> other.state() == JobState.QUEUED)
                .findFirst()
                .filter(job::equals)
                .isPresent();
    }

    Line finishing() {
        return Line.of(Ink.WAITING, symbols().spinner(menu.frame()) + " finishing the file ...");
    }

    /** The bar with a percentage, or without one if the length is unknown. */
    Line progress(JobRow job, int barWidth) {
        if (job.percent().isEmpty()) {
            return Bar.unknown(barWidth, menu.frame(), menu.look())
                    .add(Ink.STRONG, "  " + Texts.position(job.time().orElse(Duration.ZERO)))
                    .add(Ink.DIM, "  done");
        }
        double percent = menu.shownPercent(job);
        return Bar.of(percent, barWidth, menu.frame(), menu.look())
                .add(Ink.STRONG, String.format("%4d %%", (int) percent))
                .add(Ink.DIM, job.timeLeft().map(left -> "  " + Texts.duration(left) + " left").orElse(""));
    }

    /** The state as sign and word. */
    Line state(JobRow job) {
        return switch (job.state()) {
            case QUEUED -> state(Ink.WAITING, symbols().waiting(), "waiting");
            case RUNNING -> state(Ink.RUNNING, symbols().running(), "running");
            case STOPPING -> finishing();
            case COMPLETED -> state(Ink.DONE, symbols().done(), "done");
            case FAILED -> state(Ink.FAILED, symbols().failed(), "failed");
            case STOPPED -> state(Ink.STOPPED, symbols().stopped(), "stopped");
            case ABORTED -> state(Ink.STOPPED, symbols().stopped(), "aborted");
            case CANCELLED -> state(Ink.STOPPED, symbols().stopped(), "cancelled");
        };
    }

    private static Line state(Ink ink, String sign, String word) {
        return Line.of(ink, Texts.fit(sign + " " + word, STATE_WIDTH));
    }

    private String ended(JobRow job) {
        String when = job.finishedAt().map(this::when).orElse("");
        return switch (job.state()) {
            case COMPLETED -> when + ", took " + took(job);
            case STOPPED -> when + ", after " + took(job);
            case FAILED -> job.reason().orElse(when);
            case CANCELLED -> "before it started";
            default -> when;
        };
    }

    /** The time, or the day if it wasn't today. */
    String when(Instant instant) {
        boolean isToday = instant.atZone(menu.zone()).toLocalDate().equals(menu.now().toLocalDate());
        return isToday ? Texts.time(instant, menu.zone()) : Texts.day(instant, menu.now());
    }

    String took(JobRow job) {
        Instant end = job.finishedAt().orElse(menu.now().toInstant());
        return Texts.duration(Duration.between(job.startedAt().orElse(end), end));
    }

    /** What to say when a job has ended. */
    Line ending(JobRow job) {
        String name = Texts.shorten(job.name(), nameWidth() * 2);
        return switch (job.state()) {
            case COMPLETED -> Line.of(Ink.DONE, " " + symbols().done() + " ").add(Ink.STRONG, name + " is done.");
            case FAILED -> Line.of(Ink.FAILED, " " + symbols().failed() + " ")
                    .add(Ink.STRONG, name + " failed: " + Texts.clean(job.reason().orElse("")));
            case CANCELLED -> Line.of(Ink.STOPPED, " " + symbols().stopped() + " ")
                    .add(Ink.STRONG, name + " was taken off the list.");
            default -> Line.of(Ink.STOPPED, " " + symbols().stopped() + " ").add(Ink.STRONG, name + " was stopped.");
        };
    }

    static boolean canStop(JobRow job) {
        return job.state() == JobState.RUNNING || job.state() == JobState.QUEUED;
    }

    static boolean canRunAgain(JobRow job) {
        return job.state().isFinished() && job.state() != JobState.COMPLETED;
    }

    /** Asks whether to stop a job. The question goes away if the job ends before it is answered. */
    void askToStop(JobRow job) {
        String name = Texts.shorten(job.name(), nameWidth());
        String text;
        if (job.state() == JobState.QUEUED) {
            text = "Take " + name + " off the list? It hasn't started, so nothing is lost.";
        } else {
            String position = job.percent().isEmpty() ? "" : " at " + (int) menu.shownPercent(job) + " %";
            text = "Stop " + name + position + "? The file stays, but ends there.";
        }
        String run = menu.run();
        menu.ask(new Question(
                text,
                "yes",
                "no, keep it",
                () -> menu.ask(new Request.StopJob(run, job.number()), _ -> menu.refresh()),
                () -> menu.job(job.number()).filter(now -> now.state() == job.state()).isPresent()));
    }
}
