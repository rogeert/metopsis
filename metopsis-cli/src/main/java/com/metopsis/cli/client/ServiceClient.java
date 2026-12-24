package com.metopsis.cli.client;

import com.metopsis.cli.protocol.Answer;
import com.metopsis.cli.protocol.Deadline;
import com.metopsis.cli.protocol.EncodeOn;
import com.metopsis.cli.protocol.Greeting;
import com.metopsis.cli.protocol.Home;
import com.metopsis.cli.protocol.NewJob;
import com.metopsis.cli.protocol.PrivateFolder;
import com.metopsis.cli.protocol.Request;
import com.metopsis.cli.protocol.Settings;
import com.metopsis.cli.protocol.UnsafeFolderException;
import com.metopsis.cli.protocol.Wire;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.StandardProtocolFamily;
import java.net.UnixDomainSocketAddress;
import java.nio.channels.Channels;
import java.nio.channels.SocketChannel;
import java.nio.file.Files;
import java.time.Duration;
import java.util.Optional;

/** Asks the real service, on a new connection for each request. */
public final class ServiceClient implements Connection {

    private static final Duration PATIENCE = Duration.ofSeconds(5);

    /** The service gives FFmpeg 30 seconds to read an input, and 10 to try the graphics card. */
    private static final Duration PATIENCE_FOR_FFMPEG = Duration.ofSeconds(45);

    /** For each further input: one that answers at all rarely takes longer. */
    private static final Duration PATIENCE_FOR_ANOTHER_INPUT = Duration.ofSeconds(5);

    private final Home home;
    private final ServiceStarter starter;

    /** A client for the service in this folder. If it must be started, it gets these options. */
    public ServiceClient(Home home, StartOptions options) {
        this(home, options, ServiceStarter.START_LIMIT);
    }

    ServiceClient(Home home, StartOptions options, Duration startLimit) {
        this.home = home;
        this.starter = new ServiceStarter(home, options, startLimit);
    }

    @Override
    public StartResult start() throws ServiceException {
        return starter.start(this);
    }

    /** A service that ends in an orderly way takes this file with it. */
    @Override
    public boolean hasCrashed() {
        return Files.exists(home.state()) && service().filter(ServiceClient::isAlive).isEmpty();
    }

    /** Another program can have got the same number since, but only after the service had ended. */
    private static boolean isAlive(Greeting service) {
        return ProcessHandle.of(service.process())
                .filter(process -> process.info().startInstant()
                        .map(start -> !start.isAfter(service.startedAt()))
                        .orElse(true))
                .isPresent();
    }

    @Override
    public boolean isGone(Greeting service) {
        return !isAlive(service);
    }

    /** A service that is only waiting for a disk must not be blamed, so another question finds out. */
    @Override
    public <A extends Answer> A ask(Request<A> request) throws ServiceException {
        try {
            return askOnce(request);
        } catch (ServiceException e) {
            if (e.problem() == Problem.NO_ANSWER && !(request instanceof Request.State) && isAnswering()) {
                throw new ServiceException(Problem.TOO_SLOW, tooSlow(request), e.service(), e);
            }
            throw e;
        }
    }

    private boolean isAnswering() {
        try {
            askOnce(new Request.State());
            return true;
        } catch (ServiceException e) {
            return false;
        }
    }

    private <A extends Answer> A askOnce(Request<A> request) throws ServiceException {
        checkFolder();
        try (SocketChannel channel = SocketChannel.open(StandardProtocolFamily.UNIX)) {
            channel.connect(UnixDomainSocketAddress.of(home.socket()));
            Deadline deadline = new Deadline(channel, patienceFor(request));
            try (deadline) {
                return talk(channel, request);
            } catch (IOException e) {
                throw new ServiceException(Problem.NO_ANSWER, noAnswer(request), service(), e);
            }
        } catch (IOException e) {
            throw new ServiceException(Problem.NOT_RUNNING, "The service isn't running.", Optional.empty(), e);
        }
    }

    /**
     * Longer if the service first asks FFmpeg, which waits for a disk, a network or the graphics card. Also with FFmpeg
     * options, because a series can have very many files.
     */
    static Duration patienceFor(Request<?> request) {
        boolean canTakeLong = request instanceof Request.Probe
                || request instanceof Request.Submit(NewJob job)
                        && (job.settings() instanceof Settings.Streaming
                                || job.settings() instanceof Settings.Options
                                || job.settings().isRecipe()
                                || job.settings().encodeOn() == EncodeOn.GRAPHICS_CARD);
        if (!canTakeLong) {
            return PATIENCE;
        }
        int inputs = request instanceof Request.Submit(NewJob job) ? job.inputs().size() : 1;
        return PATIENCE_FOR_FFMPEG.plus(PATIENCE_FOR_ANOTHER_INPUT.multipliedBy(inputs - 1));
    }

    private static <A extends Answer> A talk(SocketChannel channel, Request<A> request)
            throws IOException, ServiceException {
        InputStream in = Channels.newInputStream(channel);
        OutputStream out = Channels.newOutputStream(channel);
        Greeting greeting = Wire.receiveGreeting(in);
        boolean isForAllVersions = request instanceof Request.State || request instanceof Request.StopService;
        if (!isForAllVersions && !greeting.version().equals(Wire.VERSION)) {
            throw new ServiceException(
                    Problem.OTHER_VERSION,
                    "The service is version " + greeting.version() + ", but this is " + Wire.VERSION
                            + ". Restart the service.",
                    Optional.of(greeting),
                    null);
        }
        Wire.send(out, request);
        Answer answer = Wire.receiveAnswer(in);
        if (answer instanceof Answer.Refused refused) {
            throw new ServiceException(refused);
        }
        // Each request names the type of its answer, and the service keeps to it.
        @SuppressWarnings("unchecked")
        A expected = (A) answer;
        return expected;
    }

    /** According to the file that the service writes. */
    @Override
    public Optional<Greeting> service() {
        try (InputStream in = Files.newInputStream(home.state())) {
            return Optional.of(Wire.receiveGreeting(in));
        } catch (IOException e) {
            return Optional.empty();
        }
    }

    /** A socket in a folder that others can enter could be someone else's. */
    private void checkFolder() throws ServiceException {
        try {
            if (Files.exists(home.folder())) {
                PrivateFolder.check(home.folder());
            }
        } catch (UnsafeFolderException e) {
            throw Explanations.unsafeFolder(home);
        } catch (IOException e) {
            throw Explanations.noAccess(home);
        }
    }

    private static String tooSlow(Request<?> request) {
        return request instanceof Request.Submit
                ? "This takes very long. The job may still be added: look at the list."
                : "This takes very long. Perhaps a disk or network folder doesn't answer.";
    }

    private static String noAnswer(Request<?> request) {
        return request instanceof Request.Submit
                ? "The service didn't answer. The job may have been added all the same: look at the list first."
                : "The service doesn't answer. Wait a moment and try again.";
    }
}
