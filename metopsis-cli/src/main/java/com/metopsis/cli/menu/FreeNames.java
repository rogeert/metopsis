package com.metopsis.cli.menu;

import com.metopsis.cli.protocol.Request;
import com.metopsis.cli.protocol.Settings;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Asks the service once for each new file whether its name is free, for all screens that suggest names. */
final class FreeNames {

    private record Question(Path wanted, Settings settings) {}

    private final Menu menu;
    private final Runnable onAnswer;
    private final Map<Question, Path> known = new HashMap<>();
    private final Set<Question> asked = new HashSet<>();

    /** @param onAnswer called when a better name is known */
    FreeNames(Menu menu, Runnable onAnswer) {
        this.menu = menu;
        this.onAnswer = onAnswer;
    }

    /**
     * The name the new file will really get, as far as it is known already.
     *
     * @param settings what is made; only the number of files matters
     */
    Path of(List<Picked> inputs, String ending, Settings settings) {
        Path wanted = inputs.getFirst().output(ending);
        Question question = new Question(wanted, settings);
        if (asked.add(question)) {
            List<String> locations = inputs.stream().map(Picked::location).toList();
            menu.askIfPossible(new Request.FreeName(locations, wanted.toString(), settings), answer -> {
                known.put(question, Path.of(answer.output()));
                onAnswer.run();
            });
        }
        return known.getOrDefault(question, wanted);
    }
}
