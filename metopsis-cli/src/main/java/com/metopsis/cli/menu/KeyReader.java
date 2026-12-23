package com.metopsis.cli.menu;

import java.io.IOException;
import java.util.ArrayDeque;
import java.util.Map;
import java.util.Optional;
import java.util.Queue;
import java.util.function.Consumer;
import org.jline.utils.NonBlockingReader;

/** Turns what the terminal sends into keys. */
final class KeyReader {

    private static final int CTRL_C = 3;
    private static final int BELL = 7;
    private static final int BACKSPACE = 8;
    private static final int TAB = 9;
    private static final int LINE_FEED = 10;
    private static final int RETURN = 13;
    private static final int ESCAPE = 27;
    private static final int DELETE = 127;
    private static final char ANSWER = ']';
    private static final int FIRST_PRINTABLE = 32;

    /** Terminals send a whole key at once. After this, a single Escape is the key itself. */
    private static final long KEY_MILLIS = 50;

    /** Nobody types this fast, so more than a few characters within it were pasted. */
    private static final long BURST_MILLIS = 5;
    private static final int SHORTEST_PASTE = 4;

    private static final String PASTE_BEGIN = "200~";
    private static final String PASTE_END = "\033[201~";

    private static final Map<String, Key> SEQUENCES = Map.of(
            "A", Key.Special.UP,
            "B", Key.Special.DOWN,
            "C", Key.Special.RIGHT,
            "D", Key.Special.LEFT,
            "5~", Key.Special.PAGE_UP,
            "6~", Key.Special.PAGE_DOWN);

    private final NonBlockingReader reader;
    private final Consumer<String> answers;
    private final Queue<Key> ready = new ArrayDeque<>();

    /** Answers of the terminal to questions come among the keys. They go to {@code answers}. */
    KeyReader(NonBlockingReader reader, Consumer<String> answers) {
        this.reader = reader;
        this.answers = answers;
    }

    /** The next key; empty if none comes in this time, or one that the menu doesn't know. */
    Optional<Key> read(long millis) throws IOException {
        if (!ready.isEmpty()) {
            return Optional.of(ready.remove());
        }
        int c = reader.read(millis);
        return switch (c) {
            case NonBlockingReader.READ_EXPIRED -> Optional.empty();
            case NonBlockingReader.EOF, CTRL_C -> Optional.of(Key.Special.INTERRUPT);
            case BACKSPACE, DELETE -> Optional.of(Key.Special.BACKSPACE);
            case TAB -> Optional.of(Key.Special.TAB);
            case LINE_FEED, RETURN -> Optional.of(Key.Special.ENTER);
            case ESCAPE -> readSequence();
            default -> c < FIRST_PRINTABLE ? Optional.empty() : readText((char) c);
        };
    }

    private Optional<Key> readSequence() throws IOException {
        int kind = reader.read(KEY_MILLIS);
        if (kind == NonBlockingReader.READ_EXPIRED) {
            return Optional.of(Key.Special.ESCAPE);
        }
        if (kind == ESCAPE) {
            ready.add(Key.Special.ESCAPE);
            return Optional.of(Key.Special.ESCAPE);
        }
        if (kind == ANSWER) {
            readAnswer();
            return Optional.empty();
        }
        if (kind != '[' && kind != 'O') {
            return Optional.empty();
        }
        StringBuilder sequence = new StringBuilder();
        int c;
        do {
            c = reader.read(KEY_MILLIS);
            if (c < 0) {
                return Optional.empty();
            }
            sequence.append((char) c);
        } while (c < '@');
        if (sequence.toString().equals(PASTE_BEGIN)) {
            return readPaste();
        }
        return Optional.ofNullable(SEQUENCES.get(sequence.toString()));
    }

    /** Ends with a bell, or with Escape and a backslash. */
    private void readAnswer() throws IOException {
        StringBuilder answer = new StringBuilder();
        int c = reader.read(KEY_MILLIS);
        while (c >= 0 && c != BELL && c != ESCAPE) {
            answer.append((char) c);
            c = reader.read(KEY_MILLIS);
        }
        if (c == ESCAPE) {
            reader.read(KEY_MILLIS);
        }
        answers.accept(answer.toString());
    }

    private Optional<Key> readPaste() throws IOException {
        StringBuilder text = new StringBuilder();
        while (text.indexOf(PASTE_END) < 0) {
            int c = reader.read(KEY_MILLIS);
            if (c < 0) {
                return Optional.of(new Key.Pasted(text.toString()));
            }
            text.append((char) c);
        }
        return Optional.of(new Key.Pasted(text.substring(0, text.indexOf(PASTE_END))));
    }

    /** Many terminals don't say that text was pasted, so the speed tells. */
    private Optional<Key> readText(char first) throws IOException {
        StringBuilder text = new StringBuilder().append(first);
        while (reader.peek(BURST_MILLIS) >= FIRST_PRINTABLE && reader.peek(BURST_MILLIS) != DELETE) {
            text.append((char) reader.read());
        }
        if (text.codePointCount(0, text.length()) >= SHORTEST_PASTE) {
            return Optional.of(new Key.Pasted(text.toString()));
        }
        text.codePoints().forEach(c -> ready.add(new Key.Typed(Character.toString(c))));
        return Optional.of(ready.remove());
    }
}
