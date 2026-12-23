package com.metopsis.cli.menu;

import com.metopsis.cli.client.Problem;
import com.metopsis.cli.client.ServiceException;
import com.metopsis.cli.protocol.Greeting;
import com.metopsis.cli.protocol.Request;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/** Says something and offers a few ways to go on. */
final class ChoiceScreen implements Screen {

    private record Choice(String label, Runnable action) {}

    private final Menu menu;
    private final String corner;
    private final List<String> text;
    private final List<Choice> choices;
    private final Selection selection = new Selection();

    private ChoiceScreen(Menu menu, String corner, List<String> text, List<Choice> choices) {
        this.menu = menu;
        this.corner = corner;
        this.text = text;
        this.choices = choices;
    }

    private static Choice quit(Menu menu) {
        return new Choice("Quit", menu::close);
    }

    /** Somebody stopped the service. It isn't started again without being asked for. */
    static ChoiceScreen stopped(Menu menu) {
        return new ChoiceScreen(
                menu,
                "service stopped",
                List.of("The service isn't running, so there are no jobs."),
                List.of(new Choice("Start the service", menu::startService), quit(menu)));
    }

    static ChoiceScreen crashed(Menu menu) {
        return new ChoiceScreen(
                menu,
                "service ended",
                crashText(menu),
                List.of(new Choice("Start the service again", menu::startService), quit(menu)));
    }

    /** The service has been started again already. */
    static ChoiceScreen crashedBefore(Menu menu) {
        return new ChoiceScreen(
                menu, "new list", crashText(menu), List.of(new Choice("Go on", menu::showHome), quit(menu)));
    }

    private static List<String> crashText(Menu menu) {
        return List.of(
                "The service has ended unexpectedly. The list of jobs is lost, and files that were being written may"
                        + " be incomplete.",
                "If FFmpeg is still running, it isn't under control any more: check it yourself.",
                "The log: " + menu.home().log());
    }

    static ChoiceScreen problem(Menu menu, ServiceException problem) {
        if (problem.problem() == Problem.OTHER_VERSION) {
            List<String> facts = new ArrayList<>(List.of(problem.getMessage()));
            // Every version answers this.
            menu.askIfPossible(new Request.State(), state -> facts.add(
                    state.running() + (state.running() == 1 ? " job is running" : " jobs are running")
                            + (state.waiting() == 0 ? "." : ", and " + state.waiting() + " waiting.")));
            return new ChoiceScreen(
                    menu,
                    "other version",
                    facts,
                    List.of(
                            new Choice("Quit and let the jobs finish", menu::close),
                            new Choice("Stop the jobs and restart the service", () -> askToRestart(menu))));
        }
        List<String> text = new ArrayList<>();
        text.add(problem.getMessage());
        if (problem.problem() == Problem.NO_ANSWER) {
            Optional<Greeting> service = problem.service();
            service.ifPresent(greeting -> text.add("It is process " + greeting.process() + ", started "
                    + startOf(menu, greeting) + ". If waiting doesn't help, end this process yourself; its jobs are"
                    + " lost then, and FFmpeg may go on running."));
        }
        return new ChoiceScreen(
                menu, "problem", text, List.of(new Choice("Try again", menu::startService), quit(menu)));
    }

    /** Such as {@code today at 09:14}. */
    static String startOf(Menu menu, Greeting greeting) {
        return Texts.day(greeting.startedAt(), menu.now()) + " at " + Texts.time(greeting.startedAt(), menu.zone());
    }

    private static void askToRestart(Menu menu) {
        menu.ask(new Question(
                "Stop all jobs and restart the service?",
                "stop and restart",
                "keep them",
                () -> menu.stopService(menu::startService),
                () -> true));
    }

    @Override
    public Page draw() {
        List<Line> body = new ArrayList<>();
        body.add(Line.empty());
        for (String paragraph : text) {
            Texts.wrap(paragraph, menu.width() - 6).forEach(line -> body.add(Line.of(Ink.STRONG, "   " + line)));
        }
        body.add(Line.empty());
        for (int i = 0; i < choices.size(); i++) {
            body.add(Line.of(i == 0 ? Ink.DONE : Ink.PLAIN, "   " + choices.get(i).label())
                    .selectedIf(i == selection.index()));
        }
        return new Page(
                Line.of(Ink.WAITING, menu.look().symbols().waiting() + " " + corner),
                body,
                Line.empty(),
                List.of(new Hint(menu.look().symbols().upDown(), "move"), new Hint("Enter", "choose")));
    }

    @Override
    public void onKey(Key key) {
        if (!selection.onKey(key, choices.size()) && key == Key.Special.ENTER) {
            choices.get(selection.index()).action().run();
        }
    }
}
