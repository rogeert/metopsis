package com.metopsis.cli.menu;

import com.metopsis.cli.protocol.JobRow;
import com.metopsis.cli.protocol.JobStatus;
import java.util.ArrayList;
import java.util.List;

/** The main menu: all jobs at a glance, and the way to everything else. */
final class HomeScreen implements Screen {

    private static final int MOST_WAITING = 5;

    /** "New job" and "More", with the empty lines around them. */
    private static final int FIXED_LINES = 4;

    /** The heading of a group and the empty line above it. */
    private static final int GROUP_LINES = 2;

    /** A line that can be selected. */
    private sealed interface Item {
        /** Lines that are always the same. */
        enum Fixed implements Item {
            NEW_JOB,
            ALL_JOBS,
            MORE
        }

        record Job(long number) implements Item {}
    }

    private final Menu menu;
    private final JobLines jobLines;
    private Item selected;
    private int lastIndex;

    HomeScreen(Menu menu) {
        this.menu = menu;
        this.jobLines = new JobLines(menu);
        this.selected = Item.Fixed.NEW_JOB;
    }

    HomeScreen(Menu menu, long selectedJob) {
        this(menu);
        this.selected = new Item.Job(selectedJob);
    }

    /** The jobs in the order in which they are shown, and how many are not. */
    private record Shown(List<JobRow> active, List<JobRow> waiting, List<JobRow> finished, int hidden) {

        List<Item> items() {
            List<Item> items = new ArrayList<>();
            items.add(Item.Fixed.NEW_JOB);
            for (List<JobRow> group : List.of(active, waiting, finished)) {
                group.forEach(job -> items.add(new Item.Job(job.number())));
            }
            if (hidden > 0) {
                items.add(Item.Fixed.ALL_JOBS);
            }
            items.add(Item.Fixed.MORE);
            return items;
        }
    }

    private Shown shown() {
        List<JobRow> active = menu.jobs().stream().filter(Menu::isActive).toList();
        List<JobRow> waiting = menu.jobs().stream().filter(job -> job.state() == JobStatus.WAITING).toList();
        List<JobRow> finished =
                menu.jobs().stream().filter(job -> job.state().isFinished()).toList().reversed();
        int room = menu.bodyRows() - FIXED_LINES;
        if (lines(active) + lines(waiting) + lines(finished) <= room && waiting.size() <= MOST_WAITING) {
            return new Shown(active, waiting, finished, 0);
        }
        // Two lines for "All jobs". Running jobs matter most, then those that come next.
        room -= 2;
        List<JobRow> shownActive = first(active, room - GROUP_LINES);
        room -= lines(shownActive);
        List<JobRow> shownWaiting = first(waiting, Math.min(MOST_WAITING, room - GROUP_LINES));
        room -= lines(shownWaiting);
        List<JobRow> shownFinished = first(finished, room - GROUP_LINES);
        int hidden = menu.jobs().size() - shownActive.size() - shownWaiting.size() - shownFinished.size();
        return new Shown(shownActive, shownWaiting, shownFinished, hidden);
    }

    private static int lines(List<JobRow> group) {
        return group.isEmpty() ? 0 : group.size() + GROUP_LINES;
    }

    private static List<JobRow> first(List<JobRow> group, int count) {
        return group.subList(0, Math.clamp(count, 0, group.size()));
    }

    /** The selection stays on its job when the list moves, and close to it when the job is gone. */
    private int indexOf(List<Item> items) {
        int index = items.indexOf(selected);
        if (index < 0) {
            index = Math.min(lastIndex, items.size() - 1);
            if (!isStillToCome(selected)) {
                selected = items.get(index);
            }
        }
        lastIndex = index;
        return index;
    }

    /** A job that was just added isn't in the last answer yet. */
    private boolean isStillToCome(Item item) {
        return item instanceof Item.Job(long number)
                && menu.jobs().stream().allMatch(job -> job.number() < number);
    }

    @Override
    public Page draw() {
        Shown shown = shown();
        Item now = shown.items().get(indexOf(shown.items()));
        List<Line> body = new ArrayList<>();
        body.add(Line.empty());
        body.add(Line.of(Ink.DONE, "   + New job").selectedIf(now == Item.Fixed.NEW_JOB));
        if (menu.jobs().isEmpty()) {
            body.add(Line.empty());
            body.add(Line.of(Ink.STRONG, "   Nothing to do yet. ")
                    .add(Ink.DIM, "Press Enter and pick a film or a sound file."));
        }
        addGroup(body, "NOW", shown.active(), now);
        addGroup(body, "NEXT", shown.waiting(), now);
        addGroup(body, "FINISHED", shown.finished(), now);
        if (shown.hidden() > 0) {
            body.add(Line.empty());
            body.add(Line.of(Ink.PLAIN, "   All jobs")
                    .add(Ink.DIM, "   " + shown.hidden() + " more than shown here")
                    .selectedIf(now == Item.Fixed.ALL_JOBS));
        }
        body.add(Line.empty());
        body.add(Line.of(Ink.PLAIN, "   More ...").selectedIf(now == Item.Fixed.MORE));
        return new Page(
                jobLines.counts(), body, Line.of(Ink.DIM, " You can quit at any time: the jobs go on."), hints(now));
    }

    private void addGroup(List<Line> body, String title, List<JobRow> jobs, Item now) {
        if (jobs.isEmpty()) {
            return;
        }
        body.add(Line.empty());
        body.add(Line.of(Ink.HEADING, "   " + title));
        jobs.forEach(job -> body.add(jobLines.row(job).selectedIf(now.equals(new Item.Job(job.number())))));
    }

    private List<Hint> hints(Item now) {
        List<Hint> hints = new ArrayList<>();
        hints.add(new Hint(menu.look().symbols().upDown(), "move"));
        hints.add(new Hint("Enter", now instanceof Item.Job ? "details" : "open"));
        if (now instanceof Item.Job(long number)) {
            menu.job(number).filter(JobLines::canStop).ifPresent(_ -> hints.add(new Hint("S", "stop")));
            menu.job(number).filter(JobLines::canRunAgain).ifPresent(_ -> hints.add(new Hint("R", "run again")));
        }
        hints.add(new Hint("N", "new job"));
        hints.add(new Hint("Q", "quit"));
        return hints;
    }

    @Override
    public void onKey(Key key) {
        List<Item> items = shown().items();
        Selection selection = new Selection();
        selection.set(indexOf(items));
        if (selection.onKey(key, items.size())) {
            lastIndex = selection.index();
            selected = items.get(lastIndex);
        } else if (key == Key.Special.ENTER) {
            open(items.get(selection.index()));
        } else if (key.isLetter('n')) {
            open(Item.Fixed.NEW_JOB);
        } else if (key.isLetter('q')) {
            menu.close();
        } else if (items.get(selection.index()) instanceof Item.Job(long number)) {
            menu.job(number).ifPresent(job -> onJobKey(job, key));
        }
    }

    private void onJobKey(JobRow job, Key key) {
        if (key.isLetter('s') && JobLines.canStop(job)) {
            jobLines.askToStop(job);
        } else if (key.isLetter('r') && JobLines.canRunAgain(job)) {
            new NewJobs(menu).again(job.number());
        }
    }

    private void open(Item item) {
        menu.show(switch (item) {
            case Item.Fixed.NEW_JOB -> new FileScreen(menu);
            case Item.Fixed.ALL_JOBS -> new AllJobsScreen(menu);
            case Item.Fixed.MORE -> new MoreScreen(menu);
            case Item.Job(long number) -> new DetailsScreen(menu, number, this);
        });
    }
}
