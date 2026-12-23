package com.metopsis.cli.client;

import static org.assertj.core.api.Assertions.assertThat;

import com.metopsis.cli.protocol.Cut;
import com.metopsis.cli.protocol.EncodeOn;
import com.metopsis.cli.protocol.IfTaken;
import com.metopsis.cli.protocol.NewJob;
import com.metopsis.cli.protocol.Picture;
import com.metopsis.cli.protocol.PictureSize;
import com.metopsis.cli.protocol.Quality;
import com.metopsis.cli.protocol.Request;
import com.metopsis.cli.protocol.Settings;
import com.metopsis.cli.protocol.Sound;
import java.time.Duration;
import java.util.Collections;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;

/** How long the client waits for an answer. */
class PatienceTest {

    private static final Settings CODECS =
            new Settings.Codecs(Picture.H264, Quality.NORMAL, PictureSize.ORIGINAL, Sound.AAC);

    @Test
    void waitsLongerIfTheServiceAsksFFmpegFirst() {
        assertThat(ServiceClient.patienceFor(new Request.Jobs())).hasSeconds(5);
        assertThat(ServiceClient.patienceFor(submit(CODECS))).hasSeconds(5);
        assertThat(ServiceClient.patienceFor(new Request.Probe("a.mkv"))).hasSeconds(45);
        assertThat(ServiceClient.patienceFor(submit(new Settings.Streaming()))).hasSeconds(45);
        assertThat(ServiceClient.patienceFor(submit(new Settings.Options(List.of("-an"))))).hasSeconds(45);
        for (Settings recipe : List.of(
                new Settings.Audio(), new Settings.OnePicture(Optional.empty(), Optional.empty()),
                new Settings.Pictures(2, Optional.empty()),
                new Settings.Trim(Duration.ZERO, Optional.empty(), Cut.FAST, EncodeOn.PROCESSOR),
                new Settings.Join(EncodeOn.PROCESSOR))) {
            assertThat(ServiceClient.patienceFor(submit(recipe))).as("%s", recipe).hasSeconds(45);
        }
        assertThat(ServiceClient.patienceFor(submit(CODECS.on(EncodeOn.GRAPHICS_CARD)))).hasSeconds(45);
    }

    @Test
    void waitsLongerForManyFilms() {
        NewJob job = new NewJob(
                Collections.nCopies(50, "a.mkv"), "b.mp4", IfTaken.NUMBER, new Settings.Join(EncodeOn.PROCESSOR),
                Optional.empty());

        assertThat(ServiceClient.patienceFor(new Request.Submit(job))).hasSeconds(290);
    }

    private static Request.Submit submit(Settings settings) {
        return new Request.Submit(new NewJob("a.mkv", "b", IfTaken.NUMBER, settings, Optional.empty()));
    }
}
