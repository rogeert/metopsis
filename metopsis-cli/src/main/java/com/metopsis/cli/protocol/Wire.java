package com.metopsis.cli.protocol;

import com.metopsis.cli.Program;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.EOFException;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;

/** Sends and receives messages. Each one starts with its length. */
public final class Wire {

    private static final int MAX_BYTES = 1 << 20;

    /** The first bytes of a greeting: "MTPS". Whatever else listens there isn't the service. */
    private static final int MARK = 0x4D545053;

    /** Raise it whenever a message changes, so that a service from before isn't asked what it can't understand. */
    private static final int PROTOCOL = 2;

    /** What programs compare to know whether they understand each other. */
    public static final String VERSION = Program.VERSION + ", protocol " + PROTOCOL;

    private Wire() {}

    /** Sends the greeting, after the mark. */
    public static void sendGreeting(OutputStream out, Greeting greeting) throws IOException {
        new DataOutputStream(out).writeInt(MARK);
        send(out, Greeting.class, greeting);
    }

    /** Receives the greeting. */
    public static Greeting receiveGreeting(InputStream in) throws IOException {
        if (new DataInputStream(in).readInt() != MARK) {
            throw new DamagedMessageException("another beginning than those of Metopsis");
        }
        return receive(in, Greeting.class);
    }

    /** Sends a request. */
    public static void send(OutputStream out, Request<?> request) throws IOException {
        send(out, Request.class, request);
    }

    /** Receives a request. */
    public static Request<?> receiveRequest(InputStream in) throws IOException {
        return receive(in, Request.class);
    }

    /** Sends an answer. */
    public static void send(OutputStream out, Answer answer) throws IOException {
        send(out, Answer.class, answer);
    }

    /** Receives an answer. */
    public static Answer receiveAnswer(InputStream in) throws IOException {
        return receive(in, Answer.class);
    }

    private static void send(OutputStream out, Class<?> type, Object message) throws IOException {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        RecordCodec.write(new DataOutputStream(bytes), type, message);
        if (bytes.size() > MAX_BYTES) {
            throw new IOException("The message has " + bytes.size() + " bytes; at most " + MAX_BYTES + " are allowed.");
        }
        DataOutputStream data = new DataOutputStream(out);
        data.writeInt(bytes.size());
        bytes.writeTo(data);
        data.flush();
    }

    private static <T> T receive(InputStream in, Class<T> type) throws IOException {
        int size = new DataInputStream(in).readInt();
        if (size < 0 || size > MAX_BYTES) {
            throw new DamagedMessageException("a length that isn't allowed");
        }
        byte[] bytes = in.readNBytes(size);
        if (bytes.length < size) {
            throw new EOFException("The message ended early.");
        }
        DataInputStream data = new DataInputStream(new ByteArrayInputStream(bytes));
        T message = type.cast(RecordCodec.read(data, type));
        if (data.available() > 0) {
            throw new DamagedMessageException("more in it than expected");
        }
        return message;
    }
}
