package com.metopsis.cli.menu;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.OptionalInt;
import org.jline.utils.AttributedStyle;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

class ColoursTest {

    private static final Look MANY = new Look(Symbols.RICH, true, true, false);
    private static final Look FEW = new Look(Symbols.RICH, true, false, false);
    private static final Look NONE = new Look(Symbols.RICH, false, true, false);
    private static final OptionalInt QUIET = OptionalInt.of(0x8A8A8A);

    @Test
    void readsWhatATerminalAnswers() {
        assertThat(TerminalColours.in("10;rgb:dcdc/dfdf/e4e4\n11;rgb:28/2c/34\n"))
                .contains(new TerminalColours(0xDCDFE4, 0x282C34));
        assertThat(TerminalColours.in("10;rgb:dcdc/dfdf/e4e4\n")).isEmpty();
        assertThat(TerminalColours.in("")).isEmpty();
    }

    /** The themes that come with Windows Terminal and other common ones, dark and light. */
    @ParameterizedTest
    @CsvSource({
        "CCCCCC, 0C0C0C", "DCDFE4, 282C34", "F8F8F2, 282A36", "FFFFFF, 000000", "FFFFFF, 300A24", "D3D7CF, 000000",
        "00FF00, 000000", "383A42, FAFAFA", "000000, FFFFFF", "555753, FFFFFF", "24292F, FFFFFF"
    })
    void quietTextIsReadableButQuieter(String foreground, String background) {
        TerminalColours colours =
                new TerminalColours(Integer.parseInt(foreground, 16), Integer.parseInt(background, 16));
        double ordinary = TerminalColours.contrast(colours.foreground(), colours.background());
        int quiet = colours.quiet().orElseThrow();

        assertThat(TerminalColours.contrast(quiet, colours.background()))
                .isBetween(TerminalColours.READABLE, ordinary);
        assertThat(TerminalColours.contrast(TerminalColours.rounded(quiet), colours.background()))
                .isBetween(TerminalColours.READABLE, ordinary);
    }

    @ParameterizedTest
    @CsvSource({"839496, 002B36", "657B83, FDF6E3"})
    void aThemeWithLittleContrastKeepsItsOwnColour(String foreground, String background) {
        assertThat(new TerminalColours(Integer.parseInt(foreground, 16), Integer.parseInt(background, 16)).quiet())
                .isEmpty();
    }

    @Test
    void quietTextTakesItsColourOnlyIfItIsKnown() {
        AttributedStyle ordinary = AttributedStyle.DEFAULT;

        assertThat(styleOf(Ink.DIM, false, MANY, QUIET)).isEqualTo(ordinary.foregroundRgb(QUIET.getAsInt()));
        assertThat(styleOf(Ink.DIM, false, MANY, OptionalInt.empty())).isEqualTo(ordinary);
        assertThat(styleOf(Ink.DIM, false, NONE, QUIET)).isEqualTo(ordinary);
        assertThat(styleOf(Ink.DIM, true, MANY, QUIET)).isEqualTo(Ink.DIM.selectedStyle());
        assertThat(styleOf(Ink.LINE, false, MANY, QUIET)).isEqualTo(Ink.LINE.style()).isNotEqualTo(ordinary);
    }

    private static AttributedStyle styleOf(Ink ink, boolean isSelected, Look look, OptionalInt quietColour) {
        return Line.of(ink, " x").selectedIf(isSelected).render(look, 2, quietColour).styleAt(1);
    }

    @Test
    void quietTextIsReadableOnTheSelectionToo() {
        assertThat(TerminalColours.contrast(Ink.Rgb.GREY, Ink.Rgb.SELECTION)).isGreaterThan(TerminalColours.READABLE);
    }

    @Test
    void aBarIsThinOnlyIfItsColoursCanTellItsLength() {
        assertThat(bar(45, MANY)).isEqualTo("━━━━╸━━━━━");
        assertThat(bar(100, MANY)).isEqualTo("━".repeat(10));
        assertThat(bar(45, FEW)).isEqualTo("████▌━━━━━");
        assertThat(bar(45, NONE)).isEqualTo("████▌━━━━━");
        assertThat(bar(45, new Look(Symbols.PLAIN, true, true, false))).isEqualTo("#####-----");
    }

    private static String bar(double percent, Look look) {
        return Bar.of(percent, 10, 0, look).text();
    }
}
