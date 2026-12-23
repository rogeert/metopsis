package com.metopsis.cli.protocol;

import java.io.IOException;
import java.nio.channels.SocketChannel;
import java.time.Duration;

/**
 * Closes a connection when the other side takes too long, because Java has no time limit for these sockets. Reading
 * and writing then fail.
 */
public final class Deadline implements AutoCloseable {

    private final SocketChannel channel;
    private final Thread timer;

    /** Begins to count. */
    public Deadline(SocketChannel channel, Duration limit) {
        this.channel = channel;
        this.timer = Thread.ofVirtual().start(() -> closeAfter(limit));
    }

    private void closeAfter(Duration limit) {
        try {
            Thread.sleep(limit);
            channel.close();
        } catch (InterruptedException e) {
            // It was in time.
        } catch (IOException e) {
            // Closing is all that can be done. Whoever uses the channel gets the error.
        }
    }

    /** Ends the time limit. The connection stays open. */
    @Override
    public void close() {
        timer.interrupt();
    }
}
