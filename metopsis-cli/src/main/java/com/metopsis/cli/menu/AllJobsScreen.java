package com.metopsis.cli.menu;

import com.metopsis.cli.protocol.JobRow;
import java.util.ArrayList;
import java.util.List;

/** Every job, for lists that are too long for the main menu. */
final class AllJobsScreen implements Screen {

    private static final int LINES_ABOVE_LIST = 3;

    private final Menu menu;
    private final JobLines jobLines;
    private final Selection selection = new Selection();

    AllJobsScreen(Menu menu) {
        this.menu = menu;
        this.jobLines = new JobLines(menu);
    }

    @Override
    public Page draw() {
        List<JobRow> jobs = menu.jobs().reversed();
        selection.limit(jobs.size());
        int rows = menu.bodyRows() - LINES_ABOVE_LIST;
        int first = selection.firstVisible(jobs.size(), rows);
        List<Line> body = new ArrayList<>();
        body.add(Line.empty());
        body.add(Line.of(Ink.HEADING, "   All jobs, newest first"));
        body.add(Line.empty());
        for (int i = first; i < Math.min(jobs.size(), first + rows); i++) {
            body.add(jobLines.row(jobs.get(i)).selectedIf(i == selection.index()));
        }
        return new Page(
                jobLines.counts(),
                body,
                Line.empty(),
                List.of(new Hint(menu.look().symbols().upDown(), "move"), new Hint("Enter", "details"), Hint.BACK));
    }

    @Override
    public void onKey(Key key) {
        List<JobRow> jobs = menu.jobs().reversed();
        if (selection.onKey(key, jobs.size())) {
            return;
        }
        if (key == Key.Special.ESCAPE) {
            menu.showHome();
        } else if (key == Key.Special.ENTER && !jobs.isEmpty()) {
            menu.show(new DetailsScreen(menu, jobs.get(selection.index()).number(), this));
        }
    }
}
