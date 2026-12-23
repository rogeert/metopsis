package com.metopsis.cli.menu;

import com.metopsis.cli.protocol.EncodeOn;
import com.metopsis.cli.protocol.Locations;
import com.metopsis.cli.protocol.MediaSummary;
import com.metopsis.cli.protocol.Request;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/** Step 2 of a new job: what to do with the files. */
final class GoalScreen implements Screen {

    private static final int TITLE_WIDTH = 26;
    private static final String MAKES = "   Makes  ";

    private final Menu menu;
    private final List<Picked> inputs;
    private final Optional<Before> before;
    private final List<Goal> goals;
    private final Selection selection = new Selection();
    private final Map<Goal, Path> freeNames = new HashMap<>();
    private EncodeOn encodeOn;

    /** With the settings of an old job, if this repeats one. */
    GoalScreen(Menu menu, List<Picked> inputs, Optional<Before> before) {
        this.menu = menu;
        this.inputs = inputs;
        this.before = before;
        this.goals = Goal.fitting(inputs);
        this.encodeOn = before.map(old -> old.settings().encodeOn()).orElse(EncodeOn.PROCESSOR);
        before.ifPresent(old -> selection.set(indexOf(old)));
        if (inputs.size() == 1) {
            goals.forEach(this::findFreeName);
        }
    }

    /** "Choose myself" if no goal has these settings. */
    private int indexOf(Before old) {
        return Math.toIntExact(goals.stream().takeWhile(goal -> !old.isLike(goal)).count());
    }

    private void findFreeName(Goal goal) {
        menu.askIfPossible(
                new Request.FreeName(
                        List.of(inputs.getFirst().location()), wantedFor(goal).toString(), goal.settings()),
                answer -> freeNames.put(goal, Path.of(answer.output())));
    }

    /** The input, with the old name and folder for the goal of an old job. Other goals make another file from it. */
    private List<Picked> inputsFor(Goal goal) {
        return Before.named(inputs, before.filter(old -> old.isLike(goal)));
    }

    /** The old name has what a goal adds already, such as {@code -phone}. */
    private String endingFor(Goal goal) {
        boolean hasOldName = before.filter(old -> old.isLike(goal)).flatMap(Before::output).isPresent();
        return hasOldName ? Locations.endingOf(goal.ending()).orElse("") : goal.ending();
    }

    private Path wantedFor(Goal goal) {
        return inputsFor(goal).getFirst().output(endingFor(goal));
    }

    /** Empty for "Choose myself". */
    private Optional<Goal> goal() {
        return selection.index() < goals.size() ? Optional.of(goals.get(selection.index())) : Optional.empty();
    }

    private boolean canUseGraphicsCard() {
        return goal().filter(goal -> goal.settings().canUseGraphicsCard()).isPresent();
    }

    @Override
    public Page draw() {
        List<Line> body = new ArrayList<>();
        body.add(Line.empty());
        body.add(Line.of(Ink.STRONG, "   What do you want?"));
        body.add(Line.empty());
        body.add(inputLine(menu, inputs));
        body.add(Line.empty());
        for (int i = 0; i < goals.size(); i++) {
            body.add(goalLine(i, goals.get(i).title(), goals.get(i).description()));
        }
        body.add(goalLine(goals.size(), "Choose myself ...", "picture, quality, sound and name"));
        body.add(Line.empty());
        goal().ifPresent(goal -> addResult(body, goal));
        return new Page(Line.of(Ink.DIM, "Step 2 of 2"), body, Line.empty(), hints());
    }

    private Line goalLine(int index, String title, String description) {
        boolean isSelected = index == selection.index();
        return Line.of(Ink.PLAIN, "   ")
                .add(isSelected ? Ink.STRONG : Ink.PLAIN, Texts.fit(title, TITLE_WIDTH))
                .add(Ink.DIM, description)
                .selectedIf(isSelected);
    }

    /** What the user picked, for this screen and those behind it. */
    static Line inputLine(Menu menu, List<Picked> inputs) {
        if (inputs.size() > 1) {
            return Line.of(Ink.RUNNING, "   " + inputs.size() + " files");
        }
        Picked input = inputs.getFirst();
        List<String> facts = new ArrayList<>();
        MediaSummary media = input.media();
        media.length().ifPresent(length -> facts.add(Texts.position(length)));
        media.picture().ifPresent(frame -> facts.add(frame.width() + "x" + frame.height()));
        facts.add(media.soundTracks() == 1 ? "1 audio track" : media.soundTracks() + " audio tracks");
        media.sizeBytes().ifPresent(size -> facts.add(Texts.size(size)));
        String description = String.join(", ", facts);
        int room = Math.max(TITLE_WIDTH / 2, menu.width() - description.length() - 7);
        return Line.of(Ink.RUNNING, "   " + Texts.shorten(Locations.nameOf(input.location()), room))
                .add(Ink.DIM, "   " + description);
    }

    private void addResult(List<Line> body, Goal goal) {
        int room = menu.width() - MAKES.length() - 1;
        if (inputs.size() > 1) {
            String result = goal.makesFolder() ? "one folder" : "one file";
            body.add(Line.of(Ink.DIM, MAKES).add(Ink.DONE, result + " next to each original"));
        } else {
            Path wanted = wantedFor(goal);
            Path free = freeNames.getOrDefault(goal, wanted);
            body.add(Line.of(Ink.DIM, MAKES).add(Ink.DONE, Texts.shorten(free.toString(), room)));
            if (!free.equals(wanted)) {
                String name = Texts.shorten(wanted.getFileName().toString(), room / 2);
                body.add(Line.of(Ink.DIM, " ".repeat(MAKES.length()) + name + " exists already and stays as it is."));
            }
        }
        if (canUseGraphicsCard() && encodeOn == EncodeOn.GRAPHICS_CARD) {
            body.add(Line.of(Ink.DIM, " ".repeat(MAKES.length()))
                    .add(Ink.RUNNING, "Now on the graphics card: much faster, larger file."));
        }
        if (goal.makesFolder()) {
            body.add(Line.of(Ink.DIM, " ".repeat(MAKES.length()) + "Players open the file master.m3u8 in it."));
            int leftOut = inputs.stream().mapToInt(input -> input.media().unsupportedSubtitles()).sum();
            if (leftOut > 0) {
                body.add(Line.of(Ink.WAITING, "   " + (leftOut == 1 ? "1 subtitle track is" : leftOut
                        + " subtitle tracks are") + " left out: streaming can't have that format."));
            }
        }
        boolean isHdr = inputs.stream().anyMatch(
                input -> input.media().picture().filter(MediaSummary.Frame::hdr).isPresent());
        if (isHdr && goal.losesHdr()) {
            body.add(Line.of(Ink.WAITING, "   This is an HDR film. Its colours can look pale afterwards."));
        }
    }

    private List<Hint> hints() {
        List<Hint> hints = new ArrayList<>();
        hints.add(new Hint(menu.look().symbols().upDown(), "move"));
        hints.add(new Hint("Enter", goal().isPresent() ? "start" : "next"));
        if (inputs.size() == 1 && goal().isPresent()) {
            hints.add(new Hint("C", "name"));
        }
        if (canUseGraphicsCard()) {
            hints.add(new Hint("G", encodeOn == EncodeOn.PROCESSOR ? "card on" : "card off"));
        }
        hints.add(new Hint("X", "FFmpeg"));
        hints.add(Hint.BACK);
        return hints;
    }

    @Override
    public void onKey(Key key) {
        if (selection.onKey(key, goals.size() + 1)) {
            return;
        }
        if (key == Key.Special.ESCAPE) {
            menu.show(new FileScreen(menu));
        } else if (key == Key.Special.ENTER) {
            goal().ifPresentOrElse(
                    goal -> new NewJobs(menu).add(inputsFor(goal), endingFor(goal), goal.settings().on(encodeOn)),
                    () -> menu.show(new ChooseScreen(menu, inputs, before, encodeOn, this)));
        } else if (key.isLetter('c') && inputs.size() == 1) {
            goal().ifPresent(goal -> menu.show(new NameScreen(
                    menu, inputsFor(goal).getFirst(), goal, goal.settings().on(encodeOn), nameFor(goal), this)));
        } else if (key.isLetter('g') && canUseGraphicsCard()) {
            encodeOn = encodeOn == EncodeOn.PROCESSOR ? EncodeOn.GRAPHICS_CARD : EncodeOn.PROCESSOR;
        } else if (key.isLetter('x')) {
            menu.show(new OptionsScreen(menu, inputs, before, this));
        }
    }

    private String nameFor(Goal goal) {
        return freeNames.getOrDefault(goal, wantedFor(goal)).getFileName().toString();
    }
}
