package com.metopsis.cli.client;

import com.metopsis.cli.protocol.Answer;
import com.metopsis.cli.protocol.Greeting;
import com.metopsis.cli.protocol.Refusal;
import java.util.Optional;

/** The service couldn't be asked, or didn't do what was asked. The message is for people. */
public final class ServiceException extends Exception {

    private static final long serialVersionUID = 1L;

    private final Problem problem;
    private final transient Optional<Greeting> service;
    private final Refusal refusal;

    /** A problem with a service that may have said who it is. */
    public ServiceException(Problem problem, String message, Optional<Greeting> service, Throwable cause) {
        super(message, cause);
        this.problem = problem;
        this.service = service;
        this.refusal = null;
    }

    /** A problem without a service. */
    public ServiceException(Problem problem, String message) {
        this(problem, message, Optional.empty(), null);
    }

    /** The service answered, but didn't do it. */
    public ServiceException(Answer.Refused refused) {
        super(Explanations.of(refused));
        this.problem = Problem.REFUSED;
        this.service = Optional.empty();
        this.refusal = refused.reason();
    }

    /** Whether the service refused for this reason. */
    public boolean isFor(Refusal reason) {
        return refusal == reason;
    }

    /** What kind of problem it is. */
    public Problem problem() {
        return problem;
    }

    /** The service it is about, if it said who it is. */
    public Optional<Greeting> service() {
        return service;
    }
}
