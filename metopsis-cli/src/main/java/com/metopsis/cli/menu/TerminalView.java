package com.metopsis.cli.menu;

import com.metopsis.cli.client.Connection;
import com.metopsis.cli.protocol.Home;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.util.List;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.concurrent.Executor;
import org.jline.terminal.Size;
import org.jline.terminal.Terminal;
import org.jline.terminal.TerminalBuilder;
import org.jline.utils.AttributedString;
import org.jline.utils.Display;
import org.jline.utils.InfoCmp.Capability;

/** Shows the menu in a real terminal and gives it the keys. */
public final class TerminalView {

    /** 8 pictures a second look smooth and cost little. */
    private static final long FRAME_MILLIS = 125;

    /** While an answer is awaited, so that it shows at once. */
    private static final long SHORT_FRAME_MILLIS = 20;

    private static final int MANY_COLOURS = 256;
    private static final String PASTE_MARKS_ON = "\033[?2004h";
    private static final String PASTE_MARKS_OFF = "\033[?2004l";
    private static final String DUMB = "dumb";

    private final Terminal terminal;
    private final Menu menu;
    private final Look look;
    private final StringBuilder answers = new StringBuilder();

    /** For text that matters less; empty as long as the terminal hasn't told its colours. */
    private OptionalInt quietColour = OptionalInt.empty();

    private TerminalView(Terminal terminal, Menu menu, Look look) {
        this.terminal = terminal;
        this.menu = menu;
        this.look = look;
    }

    /**
     * Shows the menu until the user closes it.
     *
     * @param plainSigns whether to use only signs that every font has, even if the terminal seems to know more
     * @return how many jobs go on; empty if this terminal can't show the menu
     */
    public static Optional<Long> run(
            Connection connection, Home home, boolean colour, boolean moving, boolean plainSigns) throws IOException {
        // Nothing waits for its threads, because a network folder that doesn't answer can hold them up for long.
        Executor executor = task -> Thread.ofVirtual().name("background").start(task);
        try (Terminal terminal = TerminalBuilder.builder().system(true).dumb(true).build()) {
            boolean canMoveCursor = terminal.getStringCapability(Capability.cursor_address) != null;
            if (terminal.getType().startsWith(DUMB) || !canMoveCursor) {
                return Optional.empty();
            }
            Symbols symbols = !plainSigns && canShowAllSigns(terminal) ? Symbols.RICH : Symbols.PLAIN;
            Integer colours = terminal.getNumericCapability(Capability.max_colors);
            Look look = new Look(symbols, colour, colours != null && colours >= MANY_COLOURS, moving);
            Menu menu = new Menu(connection, home, look, Clock.systemDefaultZone(), executor);
            new TerminalView(terminal, menu, look).show();
            return Optional.of(menu.unfinishedJobs());
        }
    }

    /** On Windows, JLine writes to the console without regard to its encoding, so only the window matters. */
    private static boolean canShowAllSigns(Terminal terminal) {
        return WindowsConsole.isWindows()
                ? !WindowsConsole.isOld() : terminal.encoding().equals(StandardCharsets.UTF_8);
    }

    private void show() throws IOException {
        Thread restore = new Thread(this::leave);
        Runtime.getRuntime().addShutdownHook(restore);
        terminal.handle(Terminal.Signal.INT, _ -> menu.close());
        terminal.enterRawMode();
        terminal.puts(Capability.enter_ca_mode);
        terminal.puts(Capability.cursor_invisible);
        // Without this, tmux and screen show the letter q for each piece of a horizontal line.
        terminal.puts(Capability.ena_acs);
        terminal.writer().write(PASTE_MARKS_ON);
        if (look.hasShades()) {
            terminal.writer().write(TerminalColours.QUESTION);
        }
        try {
            loop();
        } finally {
            leave();
            Runtime.getRuntime().removeShutdownHook(restore);
        }
    }

    /** Doesn't wait for it, so that a terminal that never answers holds up nobody. */
    private void onAnswer(String answer) {
        answers.append(answer).append('\n');
        quietColour = TerminalColours.in(answers.toString()).map(TerminalColours::quiet).orElse(OptionalInt.empty());
    }

    private void leave() {
        terminal.writer().write(PASTE_MARKS_OFF);
        terminal.puts(Capability.cursor_normal);
        terminal.puts(Capability.exit_ca_mode);
        terminal.flush();
    }

    private void loop() throws IOException {
        Display display = new Display(terminal, true);
        KeyReader keys = new KeyReader(terminal.reader(), this::onAnswer);
        int columns = 0;
        int rows = 0;
        menu.startService();
        while (!menu.isClosed()) {
            menu.tick();
            Size now = terminal.getSize();
            if (now.getColumns() != columns || now.getRows() != rows) {
                columns = now.getColumns();
                rows = now.getRows();
                menu.resize(columns, rows);
                terminal.puts(Capability.clear_screen);
                display.resize(now);
                display.reset();
            }
            int width = columns;
            List<AttributedString> lines =
                    menu.draw().stream().map(line -> line.render(look, width, quietColour)).toList();
            display.update(lines, 0);
            keys.read(menu.isBusy() ? SHORT_FRAME_MILLIS : FRAME_MILLIS).ifPresent(menu::onKey);
        }
    }
}
