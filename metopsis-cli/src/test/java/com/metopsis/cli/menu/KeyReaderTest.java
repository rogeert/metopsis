package com.metopsis.cli.menu;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.io.StringReader;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import org.jline.utils.NonBlocking;
import org.junit.jupiter.api.Test;

class KeyReaderTest {

    private final List<String> answers = new ArrayList<>();

    @Test
    void knowsTheKeysOfTheMenu() throws IOException {
        assertThat(read("\033[A\033OB\033[C\033[D\033[5~\033[6~\r\t\177\b"))
                .containsExactly(Key.Special.UP, Key.Special.DOWN, Key.Special.RIGHT, Key.Special.LEFT,
                        Key.Special.PAGE_UP, Key.Special.PAGE_DOWN, Key.Special.ENTER, Key.Special.TAB,
                        Key.Special.BACKSPACE, Key.Special.BACKSPACE);
    }

    @Test
    void readsShortTextAsSingleCharacters() throws IOException {
        assertThat(read("né你")).containsExactly(new Key.Typed("n"), new Key.Typed("é"), new Key.Typed("你"));
        assertThat(read("😀")).containsExactly(new Key.Typed("😀"));
    }

    @Test
    void takesTextThatComesAtOnceAsPasted() throws IOException {
        assertThat(read("\"C:\\a b.mkv\"")).containsExactly(new Key.Pasted("\"C:\\a b.mkv\""));
        assertThat(read("\033[200~ab\033[201~")).containsExactly(new Key.Pasted("ab"));
    }

    @Test
    void endsWithTheInput() throws IOException {
        assertThat(new KeyReader(NonBlocking.nonBlocking("test", new StringReader("")), _ -> { }).read(1000))
                .contains(Key.Special.INTERRUPT);
        assertThat(read("\3")).containsExactly(Key.Special.INTERRUPT);
    }

    @Test
    void keepsAnswersOfTheTerminalApartFromKeys() throws IOException {
        assertThat(read("n\033]10;rgb:1/2/3\033\\\033]11;rgb:4/5/6\007\033[?61;4c\3"))
                .containsExactly(new Key.Typed("n"));
        assertThat(answers).containsExactly("10;rgb:1/2/3", "11;rgb:4/5/6");
    }

    /** All keys up to the end of the input. */
    private List<Key> read(String text) throws IOException {
        KeyReader reader = new KeyReader(NonBlocking.nonBlocking("test", new StringReader(text)), answers::add);
        List<Key> keys = new ArrayList<>();
        while (true) {
            Optional<Key> next = reader.read(1000);
            if (next.isEmpty()) {
                continue;
            }
            Key key = next.get();
            if (key == Key.Special.INTERRUPT) {
                return keys.isEmpty() ? List.of(key) : keys;
            }
            keys.add(key);
        }
    }
}
