package com.metopsis.cli.client;

import com.metopsis.cli.protocol.Answer;
import com.metopsis.cli.protocol.Greeting;
import com.metopsis.cli.protocol.Request;
import java.util.Optional;

/** Asks the service. Tests answer themselves. */
public interface Connection {

    /**
     * Sends a request and waits for the answer.
     *
     * @throws ServiceException if there is no answer, or the service refused; the message says why
     */
    <A extends Answer> A ask(Request<A> request) throws ServiceException;

    /**
     * Starts the service unless it runs already, and waits until it answers.
     *
     * @return what was found
     * @throws ServiceException if it can't be started; the message says why
     */
    StartResult start() throws ServiceException;

    /** Which process the service is; empty if that isn't known. */
    Optional<Greeting> service();

    /** Whether the process of this service has ended. It goes on for a moment after its last answer. */
    boolean isGone(Greeting service);

    /** Whether the last service ended without being asked to. */
    boolean hasCrashed();
}
