package com.metopsis.core;

import java.io.IOException;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.stream.Stream;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Which encoders of graphics cards are worth a try on this computer. Intel's aren't used: that was decided for the whole
 * library.
 *
 * @param system the name that Java has for the operating system
 * @param drivers where Linux lists the graphics cards
 */
record GraphicsCards(String system, Path drivers) {

    private static final Logger LOG = LoggerFactory.getLogger(GraphicsCards.class);

    private static final String SYSTEM_NAME_PROPERTY = "os.name";
    private static final String MAC = "Mac";
    private static final String WINDOWS = "Windows";

    /** A card can show a screen and compute. This is the second part, which needs no rights of an administrator. */
    private static final String COMPUTING_PARTS = "renderD*";
    private static final String MAKER = "device/vendor";
    private static final String AMD = "0x1002";
    private static final String DEVICES = "/dev/dri/";

    static GraphicsCards ofThisComputer() {
        return new GraphicsCards(System.getProperty(SYSTEM_NAME_PROPERTY), Path.of("/sys/class/drm"));
    }

    static boolean areUsedFor(VideoCodec codec) {
        return NvidiaEncoder.of(codec).isPresent();
    }

    /** Those for this codec, the best first. */
    List<VideoEncoder> encodersFor(VideoCodec codec) {
        Stream<? extends CardEncoder> encoders;
        if (system.startsWith(MAC)) {
            encoders = AppleEncoder.of(codec).stream();
        } else if (system.startsWith(WINDOWS)) {
            encoders = Stream.concat(NvidiaEncoder.of(codec).stream(), AmdWindowsEncoder.of(codec).stream());
        } else {
            encoders = Stream.concat(
                    NvidiaEncoder.of(codec).stream(),
                    amdCards().stream().map(card -> AmdLinuxEncoder.of(codec, card)).flatMap(Optional::stream));
        }
        return encoders.map(card -> VideoEncoder.onGraphicsCard(codec, card)).toList();
    }

    private List<String> amdCards() {
        List<String> cards = new ArrayList<>();
        if (!Files.isDirectory(drivers)) {
            return cards;
        }
        try (DirectoryStream<Path> all = Files.newDirectoryStream(drivers, COMPUTING_PARTS)) {
            for (Path card : all) {
                Path maker = card.resolve(MAKER);
                if (Files.isReadable(maker) && Files.readString(maker).strip().equals(AMD)) {
                    cards.add(DEVICES + card.getFileName());
                }
            }
        } catch (IOException e) {
            LOG.debug("The graphics cards in {} can't be listed.", drivers, e);
        }
        return cards.stream().sorted().toList();
    }
}
