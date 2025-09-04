package com.metopsis.impl.job.statemachine;


import com.metopsis.api.job.Job;
import com.metopsis.api.job.JobEvent;
import com.metopsis.api.job.JobState;
import com.metopsis.api.job.statemachine.Transition;
import com.metopsis.api.job.statemachine.TransitionConfiguration;
import com.metopsis.api.job.statemachine.TransitionKey;
import lombok.NonNull;

import java.util.Map;
import java.util.Objects;
import java.util.Optional;

public class JobTransitionConfiguration implements TransitionConfiguration<Job, JobState, JobEvent> {
    
    private final Map<JobTransitionKey, JobTransition> transitions;

    public JobTransitionConfiguration(@NonNull final Map<JobTransitionKey, JobTransition> transitions) {
        this.transitions = Objects.requireNonNull(transitions, "Transitions cannot be null");
    }

    @NonNull
    @Override
    public Optional<Transition<Job, JobState, JobEvent>> getTransition(
            @NonNull final TransitionKey<JobState, JobEvent> transitionKey) {
        return Optional.ofNullable(transitions.get(transitionKey));
    }
    
}
