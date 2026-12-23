package com.metopsis.spring;

import com.metopsis.engine.JobEngine;
import com.metopsis.engine.JobListener;
import com.metopsis.engine.JobSnapshot;
import com.metopsis.engine.JobState;
import java.util.ArrayList;
import java.util.List;
import org.springframework.beans.factory.DisposableBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/** Listeners as an application would have them: they use the engine and a store. */
final class Recorder implements JobListener {

    private final JobEngine engine;
    private final Store store;

    Recorder(JobEngine engine, Store store) {
        this.engine = engine;
        this.store = store;
    }

    @Override
    public void changed(JobSnapshot job) {
        if (engine.find(job.id()).isPresent()) {
            store.add(job.state());
        }
    }

    /** Stands for a database. It keeps each state once, because progress repeats it. */
    static final class Store implements DisposableBean {

        private final List<JobState> states = new ArrayList<>();
        private boolean isClosed;

        synchronized void add(JobState state) {
            if (isClosed) {
                throw new IllegalStateException("The store is closed.");
            }
            if (states.isEmpty() || states.getLast() != state) {
                states.add(state);
            }
            notifyAll();
        }

        synchronized List<JobState> states() {
            return List.copyOf(states);
        }

        synchronized void await(JobState state) throws InterruptedException {
            while (!states.contains(state)) {
                wait();
            }
        }

        @Override
        public synchronized void destroy() {
            isClosed = true;
        }
    }

    @Configuration(proxyBeanMethods = false)
    static class Beans {

        /** Made after the engine, so Spring destroys it before the engine. */
        @Bean
        Store store(JobEngine engine) {
            return new Store();
        }

        @Bean
        Recorder recorder(JobEngine engine, Store store) {
            return new Recorder(engine, store);
        }
    }
}
