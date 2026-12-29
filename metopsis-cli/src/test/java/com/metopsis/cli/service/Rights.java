package com.metopsis.cli.service;

import static org.junit.jupiter.api.Assumptions.assumeFalse;

/** What the tests of the real service need. */
public final class Rights {

    private Rights() {}

    /** Skips the test for root and administrators, as the service refuses to run with their rights. */
    public static void requireOrdinary() {
        assumeFalse(OperatingSystem.hasAdministratorRights(), "needs an ordinary user: the service has no other");
    }
}
