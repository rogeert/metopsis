package com.metopsis.spring;

import com.metopsis.engine.JobEngine;
import com.metopsis.engine.JobListener;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.context.ApplicationContext;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.context.SmartLifecycle;

/**
 * Connects the listeners when the application has started, and closes the engine before any bean is destroyed. So
 * listeners can use other beans, such as a database, until the last change.
 */
final class JobEngineLifecycle implements SmartLifecycle {

    /**
     * Lower phases start earlier and stop later: before the web server and after it, which uses the 2048 phases below
     * the default. Thread pools of Spring stop still later.
     */
    static final int PHASE = DEFAULT_PHASE - 4096;

    private static final Logger LOG = LoggerFactory.getLogger(JobEngineLifecycle.class);

    private final JobEngine engine;
    private final ObjectProvider<JobListener> listeners;
    private final ApplicationContext context;
    private volatile boolean isConnected;

    JobEngineLifecycle(JobEngine engine, ObjectProvider<JobListener> listeners, ApplicationContext context) {
        this.engine = engine;
        this.listeners = listeners;
        this.context = context;
    }

    /** Asks for the listeners only now, because they may have the engine injected. */
    @Override
    public void start() {
        listeners.orderedStream().forEach(this::connect);
        isConnected = true;
    }

    /** An application may have added it already, or have one listener under two bean names. Then nothing is missing. */
    private void connect(JobListener listener) {
        try {
            engine.addListener(listener);
        } catch (IllegalArgumentException alreadyAdded) {
            LOG.debug("{} was already added to the job engine.", listener);
        }
    }

    /** A context that is only stopped can start again, but a closed engine can't. */
    @Override
    public void stop() {
        if (isClosing()) {
            engine.close();
            isConnected = false;
        } else {
            engine.stopAll();
        }
    }

    private boolean isClosing() {
        return context instanceof ConfigurableApplicationContext closeable && closeable.isClosed();
    }

    /** Stays true after a stop: the listeners are still connected, and the engine has yet to be closed. */
    @Override
    public boolean isRunning() {
        return isConnected;
    }

    /** Jobs go on while a test context is only set aside. */
    @Override
    public boolean isPauseable() {
        return false;
    }

    @Override
    public int getPhase() {
        return PHASE;
    }
}
