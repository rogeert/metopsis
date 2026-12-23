package com.metopsis.cli.menu;

import com.metopsis.cli.Program;
import com.metopsis.cli.protocol.Answer;
import com.metopsis.cli.protocol.JobRow;
import com.metopsis.cli.protocol.Request;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/** What is needed less often, and facts about the service. */
final class MoreScreen implements Screen {

    private static final int TITLE_WIDTH = 22;
    private static final int LABEL_WIDTH = 11;

    private enum Item {
        STOP_ALL("Stop all jobs", "running ones end early, waiting ones are cancelled"),
        CLEAR("Clear finished jobs", "takes them off the list; their files stay"),
        STOP_SERVICE("Stop the service", "running jobs end early, waiting ones are cancelled"),
        HELP("Help", "all keys and commands"),
        QUIT("Quit", "the jobs go on");

        private final String title;
        private final String description;

        Item(String title, String description) {
            this.title = title;
            this.description = description;
        }
    }

    private final Menu menu;
    private final Selection selection = new Selection();
    private Optional<Answer.ServiceState> service = Optional.empty();

    MoreScreen(Menu menu) {
        this.menu = menu;
        menu.ask(new Request.State(), state -> service = Optional.of(state));
    }

    private Item item() {
        return Item.values()[selection.index()];
    }

    @Override
    public Page draw() {
        List<Line> body = new ArrayList<>();
        body.add(Line.empty());
        for (Item item : Item.values()) {
            boolean isSelected = item == item();
            body.add(Line.of(Ink.PLAIN, "   ")
                    .add(isSelected ? Ink.STRONG : Ink.PLAIN, Texts.fit(item.title, TITLE_WIDTH))
                    .add(Ink.DIM, item.description)
                    .selectedIf(isSelected));
        }
        body.add(Line.empty());
        service.ifPresent(state -> {
            body.add(fact("Service")
                    .add(Ink.DONE, menu.look().symbols().running() + " running")
                    .add(Ink.DIM, menu.service()
                            .map(greeting -> " since " + ChoiceScreen.startOf(menu, greeting) + ", process "
                                    + greeting.process())
                            .orElse("")));
            String versions = "Metopsis " + Program.VERSION + ", FFmpeg " + state.ffmpegVersion();
            body.add(fact("Version").add(Ink.PLAIN, Texts.shorten(versions, menu.width() - LABEL_WIDTH - 4)));
            body.add(fact("At once").add(Ink.PLAIN, state.maxRunning() == 1 ? "1 job" : state.maxRunning() + " jobs"));
            body.add(fact("Log").add(
                    Ink.PLAIN, Texts.shorten(menu.home().log().toString(), menu.width() - LABEL_WIDTH - 4)));
        });
        return new Page(
                Line.of(Ink.DIM, "More"), body, Line.empty(),
                List.of(new Hint(menu.look().symbols().upDown(), "move"), new Hint("Enter", "choose"), Hint.BACK));
    }

    private static Line fact(String label) {
        return Line.of(Ink.DIM, "   " + Texts.fit(label, LABEL_WIDTH));
    }

    @Override
    public void onKey(Key key) {
        if (selection.onKey(key, Item.values().length)) {
            return;
        }
        if (key == Key.Special.ESCAPE) {
            menu.showHome();
        } else if (key == Key.Special.ENTER) {
            switch (item()) {
                case STOP_ALL -> askToStopAll();
                case CLEAR -> askToClear();
                case STOP_SERVICE -> askToStopService();
                case HELP -> menu.show(new HelpScreen(menu, this));
                case QUIT -> menu.close();
            }
        }
    }

    private long unfinished() {
        return menu.jobs().stream().map(JobRow::state).filter(state -> !state.isFinished()).count();
    }

    private void askToStopAll() {
        if (unfinished() == 0) {
            menu.say(Line.of(Ink.DIM, " No job is running or waiting."));
            return;
        }
        menu.ask(new Question(
                unfinished() == 1 ? "Stop the only job that isn't finished?" : "Stop all " + unfinished() + " jobs?",
                "stop",
                "keep them",
                () -> menu.ask(new Request.StopAll(), _ -> menu.showHome()),
                () -> unfinished() > 0));
    }

    private void askToClear() {
        long finished = menu.jobs().size() - unfinished();
        if (finished == 0) {
            menu.say(Line.of(Ink.DIM, " No job has finished."));
            return;
        }
        menu.ask(new Question(
                (finished == 1 ? "Take the finished job" : "Take all " + finished + " finished jobs")
                        + " off the list? The files stay.",
                "clear",
                "keep them",
                () -> menu.ask(new Request.Clear(), cleared -> {
                    menu.showHome();
                    if (cleared.kept() > 0) {
                        menu.say(Line.of(Ink.PLAIN, " " + Texts.keptJobs(cleared.kept())));
                    }
                }),
                () -> true));
    }

    private void askToStopService() {
        String jobs = unfinished() == 0
                ? "" : " and its " + (unfinished() == 1 ? "unfinished job" : unfinished() + " unfinished jobs");
        menu.ask(new Question(
                "Stop the service" + jobs + "?",
                "stop",
                "keep it",
                () -> menu.stopService(() -> menu.show(ChoiceScreen.stopped(menu))),
                () -> true));
    }
}
