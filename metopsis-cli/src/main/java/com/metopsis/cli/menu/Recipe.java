package com.metopsis.cli.menu;

import com.metopsis.cli.protocol.Cut;
import com.metopsis.cli.protocol.Settings;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;
import java.util.function.Predicate;

/** Steps of the menu that lead to a recipe of core, with a screen of their own. */
enum Recipe {
    SOUND(
            "Only the sound ...", "as M4A, MP3 or FLAC",
            inputs -> inputs.stream().allMatch(input -> input.isFilm() && input.hasSound()), SoundScreen::new),
    PICTURES(
            "Pictures from it ...", "one, or several from the whole film",
            inputs -> inputs.size() == 1 && inputs.getFirst().isFilm(), PicturesScreen::new),
    PART(
            "Cut out a part ...", "from one time to another", inputs -> inputs.size() == 1, PartScreen::new),
    JOIN(
            "Join into one film ...", "one after the other, in your order",
            inputs -> inputs.size() > 1 && inputs.stream().allMatch(Picked::isFilm), JoinScreen::new);

    /** Makes the screen of a recipe, with the settings of an old job if this repeats one. */
    private interface Opener {
        Screen open(Menu menu, List<Picked> inputs, Optional<Before> before, Screen previous);
    }

    private final String title;
    private final String description;
    private final Predicate<List<Picked>> fits;
    private final Opener opener;

    Recipe(String title, String description, Predicate<List<Picked>> fits, Opener opener) {
        this.title = title;
        this.description = description;
        this.fits = fits;
        this.opener = opener;
    }

    /** Those that make sense for these inputs. */
    static List<Recipe> fitting(List<Picked> inputs) {
        return Arrays.stream(values()).filter(recipe -> recipe.fits.test(inputs)).toList();
    }

    /** The one with such settings; empty for all others. */
    static Optional<Recipe> of(Settings settings) {
        return switch (settings) {
            case Settings.Audio _ -> Optional.of(SOUND);
            case Settings.OnePicture _, Settings.Pictures _ -> Optional.of(PICTURES);
            case Settings.Trim _ -> Optional.of(PART);
            case Settings.Join _ -> Optional.of(JOIN);
            case Settings.Codecs _, Settings.Options _, Settings.Streaming _ -> Optional.empty();
        };
    }

    String title() {
        return title;
    }

    String description() {
        return description;
    }

    Screen open(Menu menu, List<Picked> inputs, Optional<Before> before, Screen previous) {
        return opener.open(
                menu, inputs, before.filter(old -> of(old.settings()).filter(this::equals).isPresent()), previous);
    }
}
