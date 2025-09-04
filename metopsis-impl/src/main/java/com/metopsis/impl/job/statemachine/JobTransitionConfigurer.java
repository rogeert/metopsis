package com.metopsis.impl.job.statemachine;


import com.metopsis.api.job.Job;
import com.metopsis.api.job.JobEvent;
import com.metopsis.api.job.JobState;
import com.metopsis.api.job.statemachine.TransitionConfiguration;
import com.metopsis.api.job.statemachine.TransitionConfigurer;
import com.metopsis.api.job.statemachine.TransitionKey;

import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Consumer;

public class JobTransitionConfigurer implements TransitionConfigurer<Job, JobState, JobEvent> {
    
    private static final Consumer<Job> EMPTY_ACTION = j -> {};
    
    private final Map<JobTransitionKey, JobTransition> transitionsMap = new ConcurrentHashMap<>();

    @Override
    public TransitionConfigurer<Job, JobState, JobEvent> register(
            TransitionKey<JobState, JobEvent> transitionKey, JobState toState) {
    
        return this.register(transitionKey, toState, EMPTY_ACTION);
    }

    @Override
    public TransitionConfigurer<Job, JobState, JobEvent> register(
            TransitionKey<JobState, JobEvent> transitionKey, JobState toState,
            Consumer<Job> action) {

        return this.register(transitionKey, toState, Collections.singletonList(action), Collections.emptyList());
    }

    @Override
    public TransitionConfigurer<Job, JobState, JobEvent> register(
            TransitionKey<JobState, JobEvent> transitionKey, JobState toState,
            List<Consumer<Job>> preTransitionAction,
            List<Consumer<Job>> postTransitionAction) {
    
        final JobTransition transition = new JobTransition(transitionKey.getSource(), transitionKey.getEvent(), toState,
                preTransitionAction, postTransitionAction);
        
        this.transitionsMap.put((JobTransitionKey) transitionKey, transition);

        return this;
    }

    @Override
    public TransitionConfiguration<Job, JobState, JobEvent> build() {
        return new JobTransitionConfiguration(this.transitionsMap);
    }

}
