package com.metopsis.engine;

import java.time.Duration;

/**
 * How much patience the engine has with a listener. A listener is stuck when both of the first two limits are passed.
 *
 * @param waiting how many changes may wait for it
 * @param call how long one call may take
 * @param closing how long closing the engine waits for the last changes to be delivered
 */
record ListenerLimits(int waiting, Duration call, Duration closing) {

    static final ListenerLimits DEFAULTS = new ListenerLimits(1000, Duration.ofSeconds(10), Duration.ofSeconds(5));
}
