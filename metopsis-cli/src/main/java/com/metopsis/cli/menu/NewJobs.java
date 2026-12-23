package com.metopsis.cli.menu;

import com.metopsis.cli.client.LengthOptions;
import com.metopsis.cli.client.ServiceException;
import com.metopsis.cli.protocol.Answer;
import com.metopsis.cli.protocol.IfTaken;
import com.metopsis.cli.protocol.JobStatus;
import com.metopsis.cli.protocol.Locations;
import com.metopsis.cli.protocol.NewJob;
import com.metopsis.cli.protocol.Refusal;
import com.metopsis.cli.protocol.Request;
import com.metopsis.cli.protocol.Settings;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.function.Consumer;

/** Looks at inputs and adds jobs, for all screens that lead to a new job. */
final class NewJobs {

    private static final int SHORTEST_NAME = 12;

    private final Menu menu;

    NewJobs(Menu menu) {
        this.menu = menu;
    }

    /** Finds out what is in each input, one after the other. The first one that can't be read ends it. */
    void look(List<String> locations, Consumer<List<Picked>> done, Consumer<String> failed) {
        look(locations, new ArrayList<>(), done, failed);
    }

    private void look(
            List<String> locations, List<Picked> picked, Consumer<List<Picked>> done, Consumer<String> failed) {
        if (picked.size() == locations.size()) {
            done.accept(List.copyOf(picked));
            return;
        }
        String location = locations.get(picked.size());
        menu.probe(
                location,
                input -> {
                    if (!input.isFilm() && !input.hasSound()) {
                        failed.accept(about(location, "It has neither a picture nor sound."));
                        return;
                    }
                    picked.add(input);
                    look(locations, picked, done, failed);
                },
                problem -> failed.accept(about(location, problem.getMessage())));
    }

    /** The reason matters more than the whole name. */
    private String about(String location, String problem) {
        String reason = ": " + problem;
        int room = Math.max(SHORTEST_NAME, menu.width() - reason.length() - 4);
        return Texts.shorten(Locations.nameOf(location), room) + reason;
    }

    /** Opens the screen that makes the same settings possible as those of an old job. */
    void again(long number) {
        Screen before = menu.screen();
        Screen waiting = new WaitScreen(menu, before, "Looking at it ...", true);
        menu.show(waiting);
        Consumer<String> failed = problem -> {
            if (menu.isShowing(waiting)) {
                menu.show(before);
                menu.sayProblem(problem);
            }
        };
        menu.ask(
                new Request.Details(menu.run(), number),
                old -> look(
                        List.of(old.input()),
                        inputs -> {
                            // The user can have gone elsewhere meanwhile.
                            if (menu.isShowing(waiting)) {
                                menu.run(
                                        () -> Before.of(old.settings(), old.output()),
                                        repeated -> showGoals(waiting, inputs, repeated),
                                        problem -> failed.accept(problem.getMessage()));
                            }
                        },
                        failed),
                problem -> failed.accept(problem.getMessage()));
    }

    private void showGoals(Screen waiting, List<Picked> inputs, Before before) {
        if (!menu.isShowing(waiting)) {
            return;
        }
        GoalScreen goals = new GoalScreen(menu, inputs, Optional.of(before));
        menu.show(before.settings() instanceof Settings.Options
                ? new OptionsScreen(menu, inputs, Optional.of(before), goals) : goals);
    }

    /** Adds one job for each input. A name that is taken gets a number. */
    void add(List<Picked> inputs, String ending, Settings settings) {
        Screen before = waitForService();
        add(inputs, ending, settings, new ArrayList<>(), before);
    }

    private void add(
            List<Picked> inputs, String ending, Settings settings, List<Answer.Added> added, Screen before) {
        if (added.size() == inputs.size()) {
            showResult(inputs, added);
            return;
        }
        Picked input = inputs.get(added.size());
        menu.ask(
                new Request.Submit(jobFor(input, input.output(ending), IfTaken.NUMBER, settings)),
                answer -> {
                    added.add(answer);
                    add(inputs, ending, settings, added, before);
                },
                problem -> {
                    // Those that were added before are in the list.
                    if (added.isEmpty()) {
                        menu.show(before);
                    } else {
                        menu.showHome(added.getFirst().number());
                    }
                    menu.sayProblem(about(input.location(), problem.getMessage() + wayOut(problem, before)));
                });
    }

    private Screen waitForService() {
        Screen before = menu.screen();
        menu.show(new WaitScreen(menu, before, "Adding the job ...", false));
        return before;
    }

    /** Adds a job for one input, with a name the user typed. An existing file is only replaced after a question. */
    void addNamed(Picked input, Path output, Settings settings) {
        addNamed(input, output, IfTaken.REFUSE, settings);
    }

    private void addNamed(Picked input, Path output, IfTaken ifTaken, Settings settings) {
        Screen before = waitForService();
        menu.ask(
                new Request.Submit(jobFor(input, output, ifTaken, settings)),
                answer -> showResult(List.of(input), List.of(answer)),
                problem -> {
                    menu.show(before);
                    if (problem.isFor(Refusal.OUTPUT_EXISTS)) {
                        askToReplace(input, output, Path.of(problem.detail()), settings);
                    } else {
                        menu.sayProblem(problem.getMessage() + wayOut(problem, before));
                    }
                });
    }

    /** What to do on the screen that is shown again. */
    private static String wayOut(ServiceException problem, Screen shown) {
        if (!problem.isAboutGraphicsCard()) {
            return "";
        }
        return shown instanceof GoalScreen ? " G takes the processor." : " Use the processor.";
    }

    /** @param existing the output, or the first of several files that such a job would replace */
    private void askToReplace(Picked input, Path output, Path existing, Settings settings) {
        boolean isOne = existing.equals(output);
        String name = Texts.shorten(existing.getFileName().toString(), menu.width() / (isOne ? 2 : 3));
        menu.ask(new Question(
                name + " exists already. " + (isOne ? "Replace it?" : "Replace all that are in the way?"),
                isOne ? "replace it" : "replace them",
                "another name",
                () -> addNamed(input, output, IfTaken.REPLACE, settings),
                () -> true));
    }

    private void showResult(List<Picked> inputs, List<Answer.Added> added) {
        Answer.Added first = added.getFirst();
        String text;
        if (added.size() > 1) {
            text = added.size() + " jobs added.";
        } else {
            String name = Texts.shorten(Locations.nameOf(inputs.getFirst().location()), menu.width() / 2);
            text = name + (first.state() == JobStatus.WAITING ? " waits for its turn." : " has started.");
        }
        menu.showHome(first.number());
        menu.say(Line.of(Ink.DONE, " " + menu.look().symbols().done() + " ").add(Ink.STRONG, text));
    }

    private static NewJob jobFor(Picked input, Path output, IfTaken ifTaken, Settings settings) {
        return new NewJob(
                input.location(), output.toString(), ifTaken, settings,
                LengthOptions.lengthOfResult(settings, input.media().length()));
    }
}
