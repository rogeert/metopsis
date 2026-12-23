package com.metopsis.cli.service;

import com.metopsis.cli.protocol.Answer;
import com.metopsis.cli.protocol.Refusal;

/** The service doesn't do what was asked, for a reason the client can explain. */
final class RefusedException extends Exception {

    private static final long serialVersionUID = 1L;

    private final Refusal reason;

    RefusedException(Refusal reason, String detail) {
        super(detail);
        this.reason = reason;
    }

    Answer.Refused answer() {
        return new Answer.Refused(reason, getMessage());
    }
}
