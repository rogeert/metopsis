package com.metopsis.cli.menu;

import com.metopsis.cli.protocol.MediaSummary;
import java.nio.file.Path;
import java.util.List;

/** Says what will be made, for all screens that start jobs. */
final class Result {

    private static final String MAKES = "   Makes  ";

    private Result() {}

    /** The new file, or for each input one. */
    static void add(List<Line> body, Menu menu, String text) {
        body.add(Line.of(Ink.DIM, MAKES).add(Ink.DONE, Texts.shorten(text, menu.width() - MAKES.length() - 1)));
    }

    /** @param free differs from {@code wanted} if that is taken */
    static void add(List<Line> body, Menu menu, Path wanted, Path free) {
        add(body, menu, free.toString());
        if (!free.equals(wanted)) {
            String name = Texts.shorten(wanted.getFileName().toString(), (menu.width() - MAKES.length()) / 2);
            body.add(note(name + " exists already and stays as it is."));
        }
    }

    /** Something about the new file, below it. */
    static Line note(String text) {
        return Line.of(Ink.DIM, " ".repeat(MAKES.length()) + text);
    }

    static Line onGraphicsCard() {
        return Line.of(Ink.DIM, " ".repeat(MAKES.length()))
                .add(Ink.RUNNING, "Now on the graphics card: much faster, larger file.");
    }

    static void warnIfHdr(List<Line> body, List<Picked> inputs) {
        boolean isHdr = inputs.stream().anyMatch(
                input -> input.media().picture().filter(MediaSummary.Frame::hdr).isPresent());
        if (isHdr) {
            body.add(warning("This is an HDR film. Its colours can look pale afterwards."));
        }
    }

    static void warnOfLostSubtitles(List<Line> body, List<Picked> inputs) {
        if (inputs.stream().anyMatch(input -> input.media().subtitleTracks() > 0)) {
            body.add(warning("Subtitles are left out."));
        }
    }

    static Line warning(String text) {
        return Line.of(Ink.WAITING, "   " + text);
    }
}
