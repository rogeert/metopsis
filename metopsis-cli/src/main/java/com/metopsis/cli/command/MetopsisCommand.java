package com.metopsis.cli.command;

import com.metopsis.cli.Program;
import com.metopsis.cli.client.Connection;
import com.metopsis.cli.client.ServiceClient;
import com.metopsis.cli.client.ServiceException;
import com.metopsis.cli.client.StartOptions;
import com.metopsis.cli.client.Times;
import com.metopsis.cli.menu.TerminalView;
import com.metopsis.cli.protocol.Home;
import java.io.IOException;
import java.time.Duration;
import java.util.Optional;
import java.util.concurrent.Callable;
import java.util.function.Function;
import picocli.CommandLine;
import picocli.CommandLine.Command;
import picocli.CommandLine.Model.CommandSpec;
import picocli.CommandLine.Option;
import picocli.CommandLine.Spec;

/** {@code metopsis}: the menu, or one of the commands. */
@Command(
        name = "metopsis",
        mixinStandardHelpOptions = true,
        versionProvider = MetopsisCommand.Version.class,
        subcommands = {
            StartCommand.class, AudioCommand.class, ThumbnailCommand.class, TrimCommand.class, JoinCommand.class,
            ListCommand.class, StatusCommand.class, StopCommand.class, ClearCommand.class, ServiceCommand.class
        },
        description = "Converts films and sound with FFmpeg, in the background. Without a command it opens the menu.")
public final class MetopsisCommand implements Callable<Integer> {

    /** See https://no-color.org: any text turns the colours off. */
    private static final String NO_COLOUR_VARIABLE = "NO_COLOR";

    private final Home home;
    private final Function<StartOptions, Connection> connections;

    @Option(names = "--no-color", description = "Opens the menu without colours.")
    private boolean noColour;

    @Option(names = "--calm", description = "Opens the menu without movement.")
    private boolean calm;

    @Option(names = "--ascii", description = "Opens the menu with plain signs, for fonts that lack others.")
    private boolean ascii;

    @Spec
    private CommandSpec spec;

    private MetopsisCommand(Home home, Function<StartOptions, Connection> connections) {
        this.home = home;
        this.connections = connections;
    }

    /** The whole program. */
    public static CommandLine create() {
        Home home = Home.of(System.getenv());
        return create(home, options -> new ServiceClient(home, options));
    }

    static CommandLine create(Home home, Function<StartOptions, Connection> connections) {
        MetopsisCommand metopsis = new MetopsisCommand(home, connections);
        return new CommandLine(metopsis)
                // Picocli's own guess can put colours into a file.
                .setColorScheme(CommandLine.Help.defaultColorScheme(
                        isTerminal() && wantsColour() ? CommandLine.Help.Ansi.ON : CommandLine.Help.Ansi.OFF))
                .setCaseInsensitiveEnumValuesAllowed(true)
                .registerConverter(Duration.class, MetopsisCommand::timeIn)
                .setExecutionExceptionHandler((problem, commandLine, _) -> {
                    if (problem instanceof ServiceException known) {
                        return metopsis.session().fail(known);
                    }
                    throw problem;
                });
    }

    private static Duration timeIn(String typed) {
        try {
            return Times.parse(typed);
        } catch (IllegalArgumentException e) {
            throw new CommandLine.TypeConversionException(e.getMessage());
        }
    }

    /** Tells picocli the version. */
    static final class Version implements CommandLine.IVersionProvider {
        @Override
        public String[] getVersion() {
            return new String[] {"Metopsis " + Program.VERSION};
        }
    }

    Session session() {
        return new Session(connections, spec.commandLine());
    }

    @Override
    public Integer call() throws IOException {
        if (!isTerminal()) {
            return showHelp();
        }
        boolean colour = !noColour && wantsColour();
        Optional<Long> unfinished =
                TerminalView.run(connections.apply(StartOptions.NONE), home, colour, !calm, ascii);
        if (unfinished.isEmpty()) {
            session().sayProblem("This terminal can't show the menu. These commands work everywhere:");
            return showHelp();
        }
        long jobs = unfinished.get();
        if (jobs > 0) {
            session().say((jobs == 1 ? "1 job goes" : jobs + " jobs go") + " on in the background.");
        }
        return ExitCode.DONE.number();
    }

    private static boolean isTerminal() {
        return System.console() != null && System.console().isTerminal();
    }

    private static boolean wantsColour() {
        return System.getenv().getOrDefault(NO_COLOUR_VARIABLE, "").isEmpty();
    }

    private int showHelp() {
        spec.commandLine().usage(spec.commandLine().getErr());
        return ExitCode.WRONG_USAGE.number();
    }
}
