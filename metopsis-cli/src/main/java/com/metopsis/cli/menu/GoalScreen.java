package com.metopsis.cli.menu;

import com.metopsis.cli.protocol.EncodeOn;
import com.metopsis.cli.protocol.Locations;
import com.metopsis.cli.protocol.MediaSummary;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.function.Supplier;

/** Step 2 of a new job: what to do with the files. */
final class GoalScreen implements Screen {

    /** The question and the input. */
    private static final int LINES_ABOVE_ENTRIES = 2;

    private static final int FEWEST_ENTRIES = 3;
    private static final int TITLE_WIDTH = 26;

    private final Menu menu;
    private final List<Picked> inputs;
    private final Optional<Before> before;
    private final List<Entry> entries;
    private final Selection selection = new Selection();
    private final FreeNames freeNames;
    private EncodeOn encodeOn;

    /** @param goal empty if Enter leads to another screen */
    private record Entry(String title, String description, Optional<Goal> goal, Supplier<Screen> next) {}

    /** With the settings of an old job, if this repeats one. */
    GoalScreen(Menu menu, List<Picked> inputs, Optional<Before> before) {
        this.menu = menu;
        this.inputs = inputs;
        this.before = before;
        this.entries = entries();
        this.freeNames = new FreeNames(menu, () -> {});
        this.encodeOn = before.map(old -> old.settings().encodeOn()).orElse(EncodeOn.PROCESSOR);
        before.ifPresent(old -> selection.set(indexOf(old)));
        if (inputs.size() == 1) {
            entries.forEach(entry -> entry.goal().ifPresent(this::free));
        }
    }

    private List<Entry> entries() {
        List<Goal> goals = Goal.fitting(inputs);
        List<Entry> all = new ArrayList<>();
        goals.stream().filter(Goal::isUsual).forEach(goal -> all.add(entryFor(goal)));
        Recipe.fitting(inputs).forEach(recipe -> all.add(new Entry(
                recipe.title(), recipe.description(), Optional.empty(),
                () -> recipe.open(menu, inputs, before, this))));
        goals.stream().filter(goal -> !goal.isUsual()).forEach(goal -> all.add(entryFor(goal)));
        all.add(new Entry(
                "Choose myself ...", "picture, quality, sound and name", Optional.empty(),
                () -> new ChooseScreen(menu, inputs, notFromRecipe(), encodeOn, this)));
        return all;
    }

    private static Entry entryFor(Goal goal) {
        return new Entry(goal.title(), goal.description(), Optional.of(goal), () -> {
            throw new IllegalStateException("A goal has no screen.");
        });
    }

    /** The ending of a picture or a part means nothing for a film. */
    private Optional<Before> notFromRecipe() {
        return before.filter(old -> !old.settings().isRecipe());
    }

    /** The recipe or goal with these settings, otherwise "Choose myself". */
    private int indexOf(Before old) {
        Optional<String> recipe = Recipe.of(old.settings()).map(Recipe::title);
        return (int) Math.min(entries.size() - 1, entries.stream()
                .takeWhile(entry -> !entry.goal().map(old::isLike)
                        .orElseGet(() -> recipe.filter(entry.title()::equals).isPresent()))
                .count());
    }

    private Path free(Goal goal) {
        return freeNames.of(inputsFor(goal), endingFor(goal), goal.settings());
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

    private Optional<Goal> goal() {
        return entries.get(selection.index()).goal();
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
        List<Line> result = new ArrayList<>();
        goal().ifPresent(goal -> addResult(result, goal));
        int rows = Math.max(FEWEST_ENTRIES, menu.bodyRows() - LINES_ABOVE_ENTRIES - result.size());
        int first = selection.firstVisible(entries.size(), rows);
        entries.stream().skip(first).limit(rows).forEach(entry -> body.add(entryLine(entry)));
        body.add(Line.empty());
        body.addAll(result);
        return new Page(Line.of(Ink.DIM, "Step 2 of 2"), body, Line.empty(), hints());
    }

    private Line entryLine(Entry entry) {
        boolean isSelected = entry == entries.get(selection.index());
        return Line.of(Ink.PLAIN, "   ")
                .add(isSelected ? Ink.STRONG : Ink.PLAIN, Texts.fit(entry.title(), TITLE_WIDTH))
                .add(Ink.DIM, entry.description())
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
        if (inputs.size() > 1) {
            Result.add(body, menu, (goal.makesFolder() ? "one folder" : "one file") + " next to each original");
        } else {
            Result.add(body, menu, wantedFor(goal), free(goal));
        }
        if (canUseGraphicsCard() && encodeOn == EncodeOn.GRAPHICS_CARD) {
            body.add(Result.onGraphicsCard());
        }
        if (goal.makesFolder()) {
            body.add(Result.note("Players open the file master.m3u8 in it."));
            int leftOut = inputs.stream().mapToInt(input -> input.media().unsupportedSubtitles()).sum();
            if (leftOut > 0) {
                body.add(Result.warning((leftOut == 1 ? "1 subtitle track is" : leftOut + " subtitle tracks are")
                        + " left out: streaming can't have that format."));
            }
        }
        if (goal.convertsHdr()) {
            Result.noteIfHdr(body, inputs);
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
        if (selection.onKey(key, entries.size())) {
            return;
        }
        if (key == Key.Special.ESCAPE) {
            menu.show(new FileScreen(menu));
        } else if (key == Key.Special.ENTER) {
            goal().ifPresentOrElse(
                    goal -> new NewJobs(menu).add(inputsFor(goal), endingFor(goal), goal.settings().on(encodeOn)),
                    () -> menu.show(entries.get(selection.index()).next().get()));
        } else if (key.isLetter('c') && inputs.size() == 1) {
            goal().ifPresent(goal -> menu.show(new NameScreen(
                    menu, inputsFor(goal), goal.title(), goal.ending(), goal.settings().on(encodeOn),
                    free(goal).getFileName().toString(), this)));
        } else if (key.isLetter('g') && canUseGraphicsCard()) {
            encodeOn = encodeOn == EncodeOn.PROCESSOR ? EncodeOn.GRAPHICS_CARD : EncodeOn.PROCESSOR;
        } else if (key.isLetter('x')) {
            menu.show(new OptionsScreen(menu, inputs, notFromRecipe(), this));
        }
    }
}
