package com.metopsis.impl.job.statemachine;


import com.metopsis.api.job.Job;
import com.metopsis.api.job.JobEvent;
import com.metopsis.api.job.JobState;
import com.metopsis.api.job.pubsub.EventPublisher;
import com.metopsis.api.job.statemachine.StateMachine;
import com.metopsis.api.job.statemachine.TransitionConfiguration;
import com.metopsis.impl.pubsub.FfmpegJobEventListener;
import lombok.NonNull;
import lombok.Setter;

import java.util.Objects;
import java.util.Optional;

public class JobMachineState implements StateMachine<Job, JobEvent> {

    private final TransitionConfiguration<Job, JobState, JobEvent> transitionConfiguration;
    @Setter
    private EventPublisher<FfmpegJobEventListener, Job> jobEventPublisher;

    public JobMachineState(
            @NonNull final TransitionConfiguration<Job, JobState, JobEvent> transitionConfiguration) {
        this.transitionConfiguration = Objects.requireNonNull(transitionConfiguration,
                "TransitionConfiguration is required");
    }

    @Override
    public boolean canTransition(@NonNull final Job source, @NonNull final JobEvent event) {

        final JobTransitionKey transitionKey = new JobTransitionKey(source.getState(), event);
        return canTransition(transitionKey);
    }

    @Override
    public Job transition(@NonNull final Job source,
                                @NonNull final JobEvent event) {
                
        final JobTransitionKey transitionKey = new JobTransitionKey(source.getState(), event);

        return this.transitionConfiguration.getTransition(transitionKey)
                .map(
                        transition -> {
                            transition.getPreTransactionActions().forEach(action -> action.accept(source));
                            source.updateState(transition.getDestination());
                            transition.getPostTransactionActions().forEach(action -> action.accept(source));
                            jobEventPublisher.publishAsync(event, source);
                            return source;
                        }).orElseThrow(() -> new IllegalStateException("Cannot transition from state " + source.getState() + " and event " + event));
    }

    
  private boolean canTransition(
      @NonNull final JobTransitionKey transitionKey) {

    return Optional.of(transitionKey)
        .flatMap(this.transitionConfiguration::getTransition)
        .isPresent();
  }
}
