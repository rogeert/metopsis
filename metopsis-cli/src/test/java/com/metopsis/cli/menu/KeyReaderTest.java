package com.metopsis.cli.menu;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.io.StringReader;
import java.util.ArrayList;
import java.util.List;
import org.jline.utils.NonBlocking;
import org.junit.jupiter.api.Test;

class KeyReaderTest {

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
        assertThat(new KeyReader(NonBlocking.nonBlocking("test", new StringReader(""))).read(1000))
                .contains(Key.Special.INTERRUPT);
        assertThat(read("\3")).containsExactly(Key.Special.INTERRUPT);
    }

    /** All keys up to the end of the input. */
    private static List<Key> read(String text) throws IOException {
        KeyReader reader = new KeyReader(NonBlocking.nonBlocking("test", new StringReader(text)));
        List<Key> keys = new ArrayList<>();
        while (true) {
            Key key = reader.read(1000).orElseThrow();
            if (key == Key.Special.INTERRUPT) {
                return keys.isEmpty() ? List.of(key) : keys;
            }
            keys.add(key);
        }
    }
}
