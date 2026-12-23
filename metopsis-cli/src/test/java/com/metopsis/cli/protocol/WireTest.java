package com.metopsis.cli.protocol;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatIOException;

import com.metopsis.cli.protocol.JobStatus;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.EOFException;
import java.io.IOException;
import java.lang.reflect.ParameterizedType;
import java.lang.reflect.RecordComponent;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Duration;
import java.time.Instant;
import java.util.Arrays;
import java.util.HexFormat;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Optional;
import java.util.Random;
import java.util.Set;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;

class WireTest {

    private static final Settings CODECS =
            new Settings.Codecs(Picture.H265, Quality.SMALL, PictureSize.PHONE, Sound.OPUS, EncodeOn.GRAPHICS_CARD);
    private static final JobRow ROW = new JobRow(
            7, "höl iday 你.mkv", JobStatus.RUNNING, Optional.of(Duration.ofMillis(90_500)),
            Optional.of(Duration.ofSeconds(3)), Optional.of(1.5), Optional.of(5_000_000_000L),
            Optional.of(Instant.ofEpochMilli(1_800_000_000_123L)), Optional.empty(), Optional.empty());

    static Stream<Request<?>> requests() {
        return Stream.of(
                new Request.State(),
                new Request.StopService(true),
                new Request.Probe("C:\\a b.mkv"),
                new Request.FreeName(List.of("a.mkv", "b.mkv"), "a.mp4", new Settings.Join(EncodeOn.PROCESSOR)),
                new Request.Submit(new NewJob("a", "b", IfTaken.NUMBER, CODECS, Optional.empty())),
                new Request.Submit(new NewJob("a", "b", IfTaken.REPLACE,
                        new Settings.Options(List.of("-vf", "", "scale=1:2")), Optional.of(Duration.ofNanos(1)))),
                new Request.Submit(new NewJob(
                        "a", "b", IfTaken.REFUSE, new Settings.Streaming(EncodeOn.GRAPHICS_CARD), Optional.empty())),
                new Request.Submit(new NewJob("a", "b", IfTaken.REFUSE, new Settings.Audio(), Optional.empty())),
                new Request.Submit(new NewJob("a", "b", IfTaken.REFUSE,
                        new Settings.OnePicture(Optional.of(Duration.ofMillis(1)), Optional.of(640L)),
                        Optional.empty())),
                new Request.Submit(new NewJob(
                        "a", "b", IfTaken.REFUSE, new Settings.Pictures(20, Optional.empty()), Optional.empty())),
                new Request.Submit(new NewJob("a", "b", IfTaken.REFUSE,
                        new Settings.Trim(Duration.ZERO, Optional.of(Duration.ofSeconds(9)), Cut.EXACT,
                                EncodeOn.GRAPHICS_CARD), Optional.empty())),
                new Request.Submit(new NewJob(List.of("a", "b", "a"), "c", IfTaken.REFUSE,
                        new Settings.Join(EncodeOn.PROCESSOR), Optional.empty())),
                new Request.Jobs(),
                new Request.Details("run", 7),
                new Request.StopJob("run", Long.MAX_VALUE),
                new Request.StopAll(),
                new Request.Clear());
    }

    static Stream<Answer> answers() {
        return Stream.of(
                new Answer.ServiceState(true, 1, 2, 3, 4, "9.1"),
                new Answer.ServiceStopping(3),
                new Answer.Probed(new MediaSummary(
                        Optional.empty(), Optional.of(new MediaSummary.Frame(1920, 1080, true)), 2, 3, 1,
                        Optional.of(1L), Optional.of(".mkv"))),
                new Answer.Name("a-2.mp4"),
                new Answer.Added(7, "a.jpg", List.of("a-1.jpg", "a-2.jpg"), JobStatus.WAITING),
                new Answer.JobList("run", List.of(ROW, ROW), List.of("a.mp4"), 1, Optional.of("b.dat"), false),
                new Answer.JobDetails(
                        ROW, List.of("a", "c"), "b", List.of("b-1", "b-2"), CODECS, List.of("one", "two"),
                        new Writer.Nobody()),
                new Answer.JobDetails(
                        ROW, List.of("a"), "b", List.of("b"), CODECS, List.of(), new Writer.Unknown()),
                new Answer.JobDetails(
                        ROW, List.of("a"), "b", List.of("b"), CODECS, List.of(), new Writer.Process(7)),
                new Answer.Cleared(4, 1, true),
                new Answer.JobsStopping(1, 2, false),
                new Answer.Refused(Refusal.OUTPUT_EXISTS, "a.mp4"));
    }

    @ParameterizedTest
    @MethodSource("requests")
    void requestsArriveUnchanged(Request<?> request) throws IOException {
        assertThat(Wire.receiveRequest(new ByteArrayInputStream(bytesOf(request)))).isEqualTo(request);
    }

    @ParameterizedTest
    @MethodSource("answers")
    void answersArriveUnchanged(Answer answer) throws IOException {
        assertThat(Wire.receiveAnswer(new ByteArrayInputStream(bytesOf(answer)))).isEqualTo(answer);
    }

    @Test
    void onlyAJoinHasSeveralInputs() {
        for (List<String> inputs : List.of(List.<String>of(), List.of("a", "b"))) {
            assertThatIllegalArgumentException().isThrownBy(
                    () -> new NewJob(inputs, "c", IfTaken.REFUSE, new Settings.Audio(), Optional.empty()));
        }
    }

    @Test
    void everyKindOfMessageIsTested() {
        assertThat(requests().map(Object::getClass).distinct())
                .containsExactlyInAnyOrder(Request.class.getPermittedSubclasses());
        assertThat(answers().map(Object::getClass).distinct())
                .containsExactlyInAnyOrder(Answer.class.getPermittedSubclasses());
    }

    /** Other versions must understand these for ever. If this test fails, undo the change to the message. */
    @Test
    void messagesForAllVersionsKeepTheirBytes() throws IOException {
        ByteArrayOutputStream greeting = new ByteArrayOutputStream();
        Wire.sendGreeting(greeting, new Greeting("0.1.0", "r", 258, Instant.ofEpochMilli(1)));
        assertThat(hex(greeting.toByteArray())).isEqualTo("4d545053" + "0000001e" + "00000005302e312e30"
                + "0000000172" + "0000000000000102" + "0000000000000001");
        assertThat(hex(bytesOf(new Request.State()))).isEqualTo("00000009" + "000000055374617465");
        assertThat(hex(bytesOf(new Request.StopService(true))))
                .isEqualTo("00000010" + "0000000b53746f7053657276696365" + "01");
        assertThat(hex(bytesOf(new Answer.ServiceState(false, 1, 2, 3, 4, "9"))))
                .isEqualTo("00000026" + "0000000c536572766963655374617465" + "00" + "00000001" + "00000002"
                        + "00000003" + "00000004" + "0000000139");
        assertThat(hex(bytesOf(new Answer.ServiceStopping(2))))
                .isEqualTo("00000017" + "0000000f5365727669636553746f7070696e67" + "00000002");
        assertThat(hex(bytesOf(new Answer.Refused(Refusal.STOPPING, "x"))))
                .isEqualTo("0000001c" + "000000075265667573656400000008" + "53544f5050494e47" + "0000000178");
    }

    /** If this fails, a message changed: raise the protocol number in {@link Wire}, and put the new value here. */
    @Test
    void theProtocolNumberChangesWithTheMessages() throws Exception {
        MessageDigest digest = MessageDigest.getInstance("SHA-256");
        for (Request<?> request : requests().toList()) {
            digest.update(bytesOf(request));
        }
        for (Answer answer : answers().toList()) {
            digest.update(bytesOf(answer));
        }
        Set<Class<?>> seen = new LinkedHashSet<>();
        addTypes(Request.class, seen);
        addTypes(Answer.class, seen);
        for (Class<?> type : seen) {
            digest.update(type.getSimpleName().getBytes(StandardCharsets.UTF_8));
            digest.update(Arrays.toString(type.getEnumConstants()).getBytes(StandardCharsets.UTF_8));
        }
        assertThat(seen).contains(Settings.Options.class, Picture.class, JobRow.class);
        assertThat(Wire.VERSION).endsWith(", protocol 4");
        assertThat(hex(digest.digest())).isEqualTo("4b807be7edcc42967df3bb00197f2a50fd2bc6625f9942a0295aee2f86082649");
    }

    /** All kinds of messages, and what is in them. */
    private static void addTypes(Class<?> type, Set<Class<?>> seen) {
        boolean isOurs = type.getName().startsWith("com.metopsis.");
        if (!isOurs || !seen.add(type)) {
            return;
        }
        if (type.isSealed()) {
            Arrays.stream(type.getPermittedSubclasses()).forEach(kind -> addTypes(kind, seen));
        }
        if (type.isRecord()) {
            for (RecordComponent component : type.getRecordComponents()) {
                addTypes(component.getType(), seen);
                if (component.getGenericType() instanceof ParameterizedType generic
                        && generic.getActualTypeArguments()[0] instanceof Class<?> content) {
                    addTypes(content, seen);
                }
            }
        }
    }

    @Test
    void damagedMessagesOnlyGiveAnIOException() throws IOException {
        Random random = new Random(1);
        for (Answer answer : answers().toList()) {
            for (int i = 0; i < 300; i++) {
                byte[] bytes = bytesOf(answer);
                bytes[Integer.BYTES + random.nextInt(bytes.length - Integer.BYTES)] = (byte) random.nextInt();
                try {
                    Wire.receiveAnswer(new ByteArrayInputStream(bytes));
                } catch (IOException e) {
                    // Expected for most of them. Anything else fails this test.
                }
            }
        }
    }

    @Test
    void refusesALengthThatIsTooLargeOrNegative() {
        for (int length : new int[] {-1, Integer.MAX_VALUE, (1 << 20) + 1}) {
            byte[] bytes = ByteBuffer.allocate(Integer.BYTES).putInt(length).array();
            assertThatExceptionOfType(DamagedMessageException.class)
                    .isThrownBy(() -> Wire.receiveAnswer(new ByteArrayInputStream(bytes)));
        }
    }

    @Test
    void noticesAMessageThatEndsEarlyOrGoesOn() throws IOException {
        byte[] bytes = bytesOf(new Answer.Name("a"));
        assertThatExceptionOfType(EOFException.class).isThrownBy(
                () -> Wire.receiveAnswer(new ByteArrayInputStream(Arrays.copyOf(bytes, bytes.length - 1))));
        byte[] longer = Arrays.copyOf(bytes, bytes.length + 1);
        longer[Integer.BYTES - 1]++;
        assertThatExceptionOfType(DamagedMessageException.class)
                .isThrownBy(() -> Wire.receiveAnswer(new ByteArrayInputStream(longer)));
    }

    @Test
    void refusesAGreetingOfAnotherProgram() {
        assertThatIOException().isThrownBy(
                () -> Wire.receiveGreeting(new ByteArrayInputStream("HTTP/1.1 400".getBytes())));
    }

    @Test
    void doesNotSendMoreThanTheOtherSideAccepts() {
        assertThatIOException().isThrownBy(() -> bytesOf(new Answer.Name("a".repeat(1 << 20))));
    }

    private static byte[] bytesOf(Request<?> request) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        Wire.send(out, request);
        return out.toByteArray();
    }

    private static byte[] bytesOf(Answer answer) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        Wire.send(out, answer);
        return out.toByteArray();
    }

    private static String hex(byte[] bytes) {
        return HexFormat.of().formatHex(bytes);
    }
}
