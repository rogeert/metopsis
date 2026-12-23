package com.metopsis.core;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalLong;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

/** What the recipes tell FFmpeg, and what they refuse. */
class RecipesTest {

    private static final List<String> FIXED = List.of(
            "-hide_banner", "-nostats", "-loglevel", "level+warning", "-progress", "pipe:1", "-n",
            "-abort_on", "empty_output");

    @TempDir
    private Path folder;

    /** What comes after the arguments that every recipe has. */
    private static String argumentsOf(FFmpegCommand command) {
        assertThat(command.arguments()).startsWith(FIXED.toArray(String[]::new));
        return String.join(" ", command.arguments().subList(FIXED.size(), command.arguments().size()));
    }

    private static AudioStream sound(int index, String codec, int channels, Disposition... dispositions) {
        return new AudioStream(index, Optional.of(codec), 48000, channels, Optional.empty(), OptionalLong.empty(),
                Set.of(dispositions), Map.of(), Map.of());
    }

    @ParameterizedTest
    @CsvSource({
        "aac,       2, a.m4a,  -c:a copy",
        "mp3,       2, a.m4a,  -c:a aac -b:a 192k",
        "mp3,       2, a.mp3,  -c:a copy",
        "aac,       2, a.MP3,  -c:a libmp3lame -b:a 192k",
        "aac,       1, a.mp3,  -c:a libmp3lame -b:a 192k",
        "ac3,       6, a.mp3,  -c:a libmp3lame -b:a 192k -ac 2",
        "opus,      2, a.opus, -c:a copy",
        "opus,      6, a.opus, -c:a copy",
        "ac3,       6, a.opus, -c:a libopus -b:a 128k -ac 2",
        "flac,      2, a.flac, -c:a copy",
        "ac3,       6, a.flac, -c:a flac",
        "pcm_s16le, 2, a.wav,  -c:a copy",
        "pcm_s24le, 6, a.wav,  -c:a pcm_s16le"
    })
    void copiesTheSoundIfItFitsAndEncodesItOtherwise(String codec, int channels, String target, String expected) {
        MediaInfo film = Films.info(Films.video(0, 1920, 1080), sound(1, codec, channels));

        assertThat(argumentsOf(Recipes.audioOnly(film, Path.of(target))))
                .isEqualTo("-i file:film.mkv -map 0:1 " + expected + " file:" + target);
    }

    @Test
    void takesTheTrackThatPlayersChoose() {
        MediaInfo marked = Films.info(sound(1, "aac", 2), sound(2, "aac", 2, Disposition.DEFAULT));
        MediaInfo unmarked = Films.info(sound(1, "aac", 2), sound(2, "aac", 2));

        assertThat(argumentsOf(Recipes.audioOnly(marked, Path.of("a.m4a")))).contains("-map 0:2 ");
        assertThat(argumentsOf(Recipes.audioOnly(unmarked, Path.of("a.m4a")))).contains("-map 0:1 ");
    }

    @Test
    void refusesAFilmWithoutSound() {
        MediaInfo silent = Films.info(Films.video(0, 1920, 1080));

        assertThatIllegalArgumentException()
                .isThrownBy(() -> Recipes.audioOnly(silent, Path.of("a.mp3")))
                .withMessage("There is no sound in film.mkv.");
    }

    @ParameterizedTest
    @ValueSource(strings = {"a.mp4", "a", ".mp3", "a.mp3.txt"})
    void refusesAnEndingThatIsNoSoundFile(String target) {
        MediaInfo film = Films.info(sound(0, "aac", 2));

        assertThatIllegalArgumentException()
                .isThrownBy(() -> Recipes.audioOnly(film, Path.of(target)))
                .withMessage("The name of a sound file must end in .m4a, .mp3, .opus, .flac or .wav, but this one is \""
                        + target + "\".");
    }

    @Test
    void refusesTheInputAsTheTarget() throws IOException {
        Path song = Files.createFile(folder.resolve("song.mp3"));
        Path otherName = folder.resolve("other.mp3");
        Files.createLink(otherName, song);
        MediaInfo info = Films.of(Input.of(song), sound(0, "mp3", 2));

        for (Path target : List.of(song, folder.resolve("x/../song.mp3"), otherName)) {
            assertThatIllegalArgumentException()
                    .isThrownBy(() -> Recipes.audioOnly(info, target))
                    .withMessageStartingWith("The target is the input itself: " + target);
        }
        assertThat(Recipes.audioOnly(info, folder.resolve("new.mp3")).existingOutputs()).isEmpty();
    }

    @Test
    void namesTheAddressIfThereIsNoFile() {
        MediaInfo stream = Films.of(Input.of("https://example.com/live"), Films.video(0, 1920, 1080));

        assertThatIllegalArgumentException()
                .isThrownBy(() -> Recipes.audioOnly(stream, Path.of("a.mp3")))
                .withMessage("There is no sound in https://example.com/live.");
    }
}
