package com.metopsis.cli.service;

import com.metopsis.cli.protocol.Answer;
import com.metopsis.cli.protocol.Deadline;
import com.metopsis.cli.protocol.Greeting;
import com.metopsis.cli.protocol.Home;
import com.metopsis.cli.protocol.Refusal;
import com.metopsis.cli.protocol.Request;
import com.metopsis.cli.protocol.Wire;
import com.metopsis.core.FFmpeg;
import com.metopsis.engine.EngineSettings;
import com.metopsis.engine.JobEngine;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.StandardProtocolFamily;
import java.net.UnixDomainSocketAddress;
import java.nio.channels.Channels;
import java.nio.channels.ClosedChannelException;
import java.nio.channels.ServerSocketChannel;
import java.nio.channels.SocketChannel;
import java.nio.file.Files;
import java.time.Duration;
import java.time.Instant;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/** Answers the requests of all clients: one request for each connection. */
final class Service {

    private static final Logger LOG = LoggerFactory.getLogger(Service.class);

    /** Clients are programs on the same computer, so they are fast or broken. */
    private static final Duration PATIENCE = Duration.ofSeconds(5);

    private final FFmpeg ffmpeg;
    private final EngineSettings settings;
    private final InputProbe inputs;
    private final JobEngine engine;
    private final ServiceJobs jobs;
    private final Greeting greeting;
    private final CountDownLatch askedToStop = new CountDownLatch(1);

    Service(FFmpeg ffmpeg, EngineSettings settings, Home home) {
        this.ffmpeg = ffmpeg;
        this.settings = settings;
        this.engine = JobEngine.create(ffmpeg, settings);
        this.inputs = new InputProbe(ffmpeg);
        this.jobs = new ServiceJobs(
                engine, settings, new JobTasks(inputs, ffmpeg::graphicsCard), new JobListFile(home.jobs()));
        this.greeting = new Greeting(
                Wire.VERSION, UUID.randomUUID().toString(), ProcessHandle.current().pid(), Instant.now());
    }

    /**
     * Works until a client asks it to stop and all jobs have ended. Only the holder of the lock may call this.
     *
     * @throws UnreadableListException if the list of jobs can't be read
     */
    void run(Home home) throws IOException, InterruptedException, JobListFile.NewerVersionException {
        // A service that crashed leaves its socket behind. Nobody can be using it, because we hold the lock.
        Files.deleteIfExists(home.socket());
        try (engine;
                ServerSocketChannel server = ServerSocketChannel.open(StandardProtocolFamily.UNIX)) {
            server.bind(UnixDomainSocketAddress.of(home.socket()));
            // After the socket: a damaged list is reported only once, so nothing may keep the service from doing that.
            loadJobs();
            try (OutputStream state = Files.newOutputStream(home.state())) {
                Wire.sendGreeting(state, greeting);
            }
            // When the system ends this process, core stops FFmpeg. Then no other job may take its turn.
            Runtime.getRuntime().addShutdownHook(new Thread(jobs::startNoMore, "start no more"));
            jobs.begin();
            Thread.ofPlatform().name("connections").daemon().start(() -> accept(server));
            LOG.info("The service runs: version {}, process {}, FFmpeg {}, {} jobs at once.",
                    greeting.version(), greeting.process(), ffmpeg.version(), settings.maxRunning());
            askedToStop.await();
            LOG.info("The service was asked to stop.");
            // Closed while the socket is still open, so that clients can see that it is stopping.
            jobs.end();
            engine.close();
            jobs.saveLast();
            // Before the socket closes. A client that finds the file but no service would think of a crash.
            Files.deleteIfExists(home.state());
        }
        Files.deleteIfExists(home.socket());
        LOG.info("The service has ended.");
    }

    private void loadJobs() throws UnreadableListException, JobListFile.NewerVersionException {
        try {
            jobs.load();
        } catch (IOException e) {
            throw new UnreadableListException(e);
        }
    }

    /** The list of jobs can't be read. */
    static final class UnreadableListException extends IOException {

        private static final long serialVersionUID = 1L;

        UnreadableListException(IOException cause) {
            super(cause);
        }
    }

    private void accept(ServerSocketChannel server) {
        while (server.isOpen()) {
            try {
                SocketChannel client = server.accept();
                Thread.ofVirtual().name("connection").start(() -> serve(client));
            } catch (ClosedChannelException e) {
                return;
            } catch (IOException e) {
                LOG.warn("A connection failed.", e);
            }
        }
    }

    private void serve(SocketChannel client) {
        try (client;
                InputStream in = Channels.newInputStream(client);
                OutputStream out = Channels.newOutputStream(client)) {
            Request<?> request;
            try (Deadline _ = new Deadline(client, PATIENCE)) {
                Wire.sendGreeting(out, greeting);
                request = Wire.receiveRequest(in);
            }
            Answer answer = answer(request);
            try (Deadline _ = new Deadline(client, PATIENCE)) {
                Wire.send(out, answer);
            } finally {
                if (answer instanceof Answer.ServiceStopping) {
                    askedToStop.countDown();
                }
            }
        } catch (IOException e) {
            // Clients may hang up at any time, for example when their terminal is closed.
            LOG.debug("A connection ended early.", e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    private Answer answer(Request<?> request) throws InterruptedException {
        try {
            return switch (request) {
                case Request.State() -> jobs.state(settings.maxRunning(), ffmpeg.version());
                case Request.StopService(boolean stopJobs) -> new Answer.ServiceStopping(jobs.beginClosing(stopJobs));
                case Request.Probe(String input) -> {
                    // An unfinished file can't be read, and FFmpeg gives a confusing reason.
                    jobs.requireFinished(input);
                    yield new Answer.Probed(inputs.summary(input));
                }
                case Request.FreeName(var inputs, String output, var settings) ->
                        jobs.freeName(inputs, output, settings);
                case Request.Submit(var job) -> jobs.add(job);
                case Request.Jobs() -> jobs.list(greeting.run());
                case Request.Details(String run, long number) -> {
                    checkRun(run, number);
                    yield jobs.details(number);
                }
                case Request.StopJob(String run, long number) -> {
                    checkRun(run, number);
                    yield jobs.stop(number);
                }
                case Request.StopAll() -> jobs.stopAll();
                case Request.Clear() -> jobs.clear();
            };
        } catch (RefusedException e) {
            return e.answer();
        } catch (RuntimeException e) {
            LOG.error("A request failed: {}", request.getClass().getSimpleName(), e);
            return new Answer.Refused(Refusal.INTERNAL, "");
        }
    }

    private void checkRun(String run, long number) throws RefusedException {
        if (!run.equals(greeting.run())) {
            throw new RefusedException(Refusal.UNKNOWN_JOB, String.valueOf(number));
        }
    }
}
