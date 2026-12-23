package com.metopsis.cli.menu;

import com.metopsis.cli.protocol.Locations;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;
import java.util.function.Supplier;

/** Step 1 of a new job: picking files. */
final class FileScreen implements Screen {

    private static final int LINES_ABOVE_LIST = 5;
    private static final int SIZE_WIDTH = 10;
    private static final int OTHER_WIDTH = 32;

    private final Menu menu;
    private final LastFolder lastFolder;
    private final Selection selection = new Selection();
    private final TextField search = new TextField("");
    private final Set<Path> marked = new LinkedHashSet<>();
    private Folder folder = new Folder(Optional.empty(), List.of(), true);
    private boolean isReading;
    private boolean isLooking;

    FileScreen(Menu menu) {
        this.menu = menu;
        this.lastFolder = new LastFolder(menu.home());
        read(lastFolder::read);
    }

    private void read(Supplier<Folder> reading) {
        isReading = true;
        menu.run(reading::get, this::onRead, problem -> menu.sayProblem(problem.getMessage()));
    }

    /** Begins at the first file, because that is what most people came for. */
    private void onRead(Folder newFolder) {
        isReading = false;
        folder = newFolder;
        search.set("");
        List<Folder.Entry> entries = folder.entries();
        int first = 0;
        while (first < entries.size() && entries.get(first).isFolder()) {
            first++;
        }
        selection.set(first < entries.size() ? first : Math.min(1, entries.size() - 1));
    }

    private List<Folder.Entry> entries() {
        String text = search.text().toLowerCase(Locale.ROOT);
        if (text.isEmpty()) {
            return folder.entries();
        }
        return folder.entries().stream()
                .filter(entry -> !entry.name().equals(Folder.UP))
                .filter(entry -> entry.name().toLowerCase(Locale.ROOT).contains(text))
                .toList();
    }

    @Override
    public Page draw() {
        List<Line> body = new ArrayList<>();
        body.add(Line.empty());
        body.add(Line.of(Ink.STRONG, "   Which file?")
                .add(Ink.DIM, "   Pick one, type to search, or drag a file into this window."));
        body.add(Line.empty());
        body.add(searchLine());
        body.add(Line.empty());
        if (Folder.isLocation(search.text())) {
            body.add(Line.of(Ink.DIM, "     Press Enter to use this."));
        } else {
            addEntries(body);
        }
        return new Page(Line.of(Ink.DIM, "Step 1 of 2"), body, message(), hints());
    }

    private Line searchLine() {
        Line line = Line.of(Ink.PLAIN, "   ");
        if (!Folder.isLocation(search.text())) {
            String path = folder.path().map(Path::toString).orElse("");
            boolean needsSeparator = !path.isEmpty() && !path.endsWith(path.contains("\\") ? "\\" : "/");
            line.add(Ink.HEADING, Texts.shorten(path, menu.width() / 2))
                    .add(Ink.HEADING, needsSeparator ? Path.of("").getFileSystem().getSeparator() : "");
        }
        search.addTo(line, menu.width() - line.width() - 1, menu);
        return line;
    }

    private void addEntries(List<Line> body) {
        List<Folder.Entry> entries = entries();
        selection.limit(entries.size());
        if (entries.isEmpty()) {
            body.add(Line.of(Ink.WAITING, "     " + nothing()));
            return;
        }
        int rows = menu.bodyRows() - LINES_ABOVE_LIST;
        int first = selection.firstVisible(entries.size(), rows);
        for (int i = first; i < Math.min(entries.size(), first + rows); i++) {
            body.add(entryLine(entries.get(i)).selectedIf(i == selection.index()));
        }
    }

    private String nothing() {
        if (isReading) {
            return "Reading the folder ...";
        }
        if (!folder.isReadable()) {
            return "This folder can't be read.";
        }
        return search.text().isEmpty()
                ? "There are no media files here."
                : "Nothing here has \"" + Texts.ending(search.text(), menu.width() / 3) + "\" in its name.";
    }

    private Line entryLine(Folder.Entry entry) {
        boolean isMarked = entry.target().filter(marked::contains).isPresent();
        int nameWidth = menu.width() - OTHER_WIDTH;
        Line line = Line.of(Ink.DONE, "   " + (isMarked ? menu.look().symbols().done() : " ") + " ");
        if (entry.isFolder()) {
            return line.add(Ink.HEADING, Texts.fit(entry.name(), nameWidth))
                    .add(Ink.PLAIN, " ".repeat(SIZE_WIDTH - 6) + "folder")
                    .add(Ink.DIM, entry.name().equals(Folder.UP) ? "    one up" : "");
        }
        line.add(isUnfinished(entry) ? Ink.DIM : Ink.STRONG, Texts.fit(entry.name(), nameWidth));
        if (isUnfinished(entry)) {
            return line.add(Ink.WAITING, "    being made now");
        }
        String size = Texts.size(entry.sizeBytes());
        return line.add(Ink.PLAIN, " ".repeat(Math.max(0, SIZE_WIDTH - size.length())) + size)
                .add(Ink.DIM, "    " + Texts.day(entry.changedAt(), menu.now()));
    }

    private boolean isUnfinished(Folder.Entry entry) {
        return entry.target()
                .filter(target -> menu.unfinishedFiles().stream().map(Path::of).anyMatch(target::equals))
                .isPresent();
    }

    private Line message() {
        if (isLooking) {
            return Line.of(Ink.RUNNING, " " + menu.look().symbols().spinner(menu.frame()))
                    .add(Ink.STRONG, " Looking at it ...");
        }
        if (marked.isEmpty()) {
            return Line.empty();
        }
        int count = marked.size();
        return Line.of(
                Ink.DONE,
                count == 1 ? " 1 file selected."
                        : " " + count + " files selected. Next: one job for each, or join them.");
    }

    private List<Hint> hints() {
        boolean opensFolder = current().filter(Folder.Entry::isFolder).isPresent();
        return List.of(
                new Hint(menu.look().symbols().upDown(), "move"),
                new Hint("Enter", opensFolder && marked.isEmpty() ? "open" : "next"),
                new Hint("Tab", "select several"),
                Hint.BACK);
    }

    private Optional<Folder.Entry> current() {
        List<Folder.Entry> entries = entries();
        return selection.index() < entries.size() && !Folder.isLocation(search.text())
                ? Optional.of(entries.get(selection.index()))
                : Optional.empty();
    }

    @Override
    public void onKey(Key key) {
        if (key == Key.Special.ESCAPE) {
            onEscape();
        } else if (isLooking) {
            // The answer decides what comes next.
            return;
        } else if (key instanceof Key.Pasted(String text)) {
            onPasted(text.strip());
        } else if (key == Key.Special.ENTER) {
            onEnter();
        } else if (key == Key.Special.TAB) {
            current().filter(entry -> !entry.isFolder() && !isUnfinished(entry)).ifPresent(this::mark);
        } else if (!selection.onKey(key, entries().size()) && search.onKey(key)) {
            selection.set(0);
        }
    }

    private void onEscape() {
        if (search.text().isEmpty()) {
            menu.showHome();
        } else {
            search.set("");
        }
    }

    private void mark(Folder.Entry entry) {
        Path file = entry.target().orElseThrow();
        if (!marked.remove(file)) {
            marked.add(file);
        }
        selection.onKey(Key.Special.DOWN, entries().size());
    }

    /**
     * What dragged text names.
     *
     * @param files one folder, or only files
     * @param leftOut whether there were folders among several files
     */
    private record Dragged(List<Path> files, boolean isFolder, boolean leftOut) {
        static Dragged in(String text) {
            List<Path> all = DraggedText.filesIn(text);
            if (all.size() == 1) {
                return new Dragged(all, Files.isDirectory(all.getFirst()), false);
            }
            List<Path> files = all.stream().filter(Files::isRegularFile).toList();
            return new Dragged(files, false, files.size() < all.size());
        }
    }

    /** Looks for a typed file beside the menu, because a network folder can take half a minute. */
    private void find(String text) {
        isLooking = true;
        menu.run(
                () -> Dragged.in(text),
                found -> {
                    isLooking = false;
                    if (!menu.isShowing(this)) {
                        return;
                    }
                    if (found.files().isEmpty()) {
                        menu.sayProblem("There is no such file: " + Texts.ending(text, menu.width() / 2));
                    } else {
                        use(found);
                    }
                },
                problem -> menu.sayProblem(problem.getMessage()));
    }

    /**
     * The text is in the field at once, because the rest of it or more keys can follow. What it names is used only if
     * nothing has followed until then.
     */
    private void onPasted(String text) {
        String whole = search.text() + text;
        search.set(whole);
        selection.set(0);
        if (Locations.isAddress(whole)) {
            return;
        }
        menu.run(
                () -> {
                    Dragged found = Dragged.in(text);
                    return found.files().isEmpty() ? Dragged.in(whole) : found;
                },
                found -> {
                    boolean isCurrent = menu.isShowing(this) && !isLooking && search.text().equals(whole);
                    if (isCurrent && !found.files().isEmpty()) {
                        use(found);
                    }
                },
                problem -> menu.sayProblem(problem.getMessage()));
    }

    /** One file is used at once. Several are selected, so that the user sees them first. */
    private void use(Dragged found) {
        Path first = found.files().getFirst();
        search.set("");
        if (found.leftOut()) {
            menu.sayProblem("Folders can't be selected together with files.");
        }
        if (found.isFolder()) {
            read(() -> Folder.read(first));
        } else if (found.files().size() == 1 && !found.leftOut()) {
            look(List.of(first.toString()));
        } else {
            marked.addAll(found.files());
        }
    }

    private void onEnter() {
        String text = search.text().strip();
        if (Folder.isLocation(text)) {
            onLocation(text);
        } else if (!marked.isEmpty()) {
            look(marked.stream().map(Path::toString).toList());
        } else {
            current().ifPresent(this::open);
        }
    }

    private void onLocation(String text) {
        if (Locations.isAddress(text)) {
            look(List.of(text));
            return;
        }
        find(text);
    }

    private void open(Folder.Entry entry) {
        if (entry.isFolder()) {
            read(() -> entry.target().map(Folder::read).orElseGet(Folder::ofDrives));
        } else if (isUnfinished(entry)) {
            menu.sayProblem("A job is still writing this file. Wait until it is done.");
        } else {
            look(List.of(entry.target().orElseThrow().toString()));
        }
    }

    private void look(List<String> locations) {
        isLooking = true;
        new NewJobs(menu).look(locations, this::onLooked, problem -> {
            isLooking = false;
            menu.sayProblem(problem);
        });
    }

    private void onLooked(List<Picked> inputs) {
        isLooking = false;
        if (!menu.isShowing(this)) {
            return;
        }
        folder.path().ifPresent(lastFolder::remember);
        if (Goal.fitting(inputs).isEmpty()) {
            menu.sayProblem("Films and sound files can't be mixed. Select only one kind.");
        } else {
            menu.show(new GoalScreen(menu, inputs, Optional.empty()));
        }
    }
}
