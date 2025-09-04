package com.metopsis.impl.job.statemachine;


import com.metopsis.api.job.DefaultJobEvent;
import com.metopsis.api.job.Job;
import com.metopsis.api.job.JobEvent;
import com.metopsis.api.job.JobState;
import com.metopsis.api.job.statemachine.TransitionConfigurer;
import lombok.NonNull;
import lombok.extern.slf4j.Slf4j;

import java.util.function.Consumer;

@Slf4j
public class StateMachineConfiguration {
    
    private static final StateMachineConfiguration INSTANCE = new StateMachineConfiguration();

    public static StateMachineConfiguration getInstance() {
        return INSTANCE;
    }

    public TransitionConfigurer<Job, JobState, JobEvent> transitionConfigurer() {

        return new JobTransitionConfigurer()
                .register(JobTransitionKey.of(JobState.CREATED, DefaultJobEvent.QUEUE), JobState.QUEUED, transitionLog(JobState.QUEUED))
                .register(JobTransitionKey.of(JobState.CREATED, DefaultJobEvent.FAIL), JobState.FAILED, transitionLog(JobState.FAILED))
                .register(JobTransitionKey.of(JobState.QUEUED, DefaultJobEvent.CANCEL), JobState.CANCELLED, transitionLog(JobState.CANCELLED))

                .register(JobTransitionKey.of(JobState.QUEUED, DefaultJobEvent.START), JobState.RUNNING, transitionLog(JobState.RUNNING))
                .register(JobTransitionKey.of(JobState.QUEUED, DefaultJobEvent.CANCEL), JobState.CANCELLED, transitionLog(JobState.CANCELLED))
                .register(JobTransitionKey.of(JobState.QUEUED, DefaultJobEvent.CHANGE_PRIORITY), JobState.QUEUED, transitionLog(JobState.QUEUED))

                .register(JobTransitionKey.of(JobState.RUNNING, DefaultJobEvent.PROGRESS_UPDATE), JobState.RUNNING)
                .register(JobTransitionKey.of(JobState.RUNNING, DefaultJobEvent.CANCEL), JobState.CANCELLED, transitionLog(JobState.CANCELLED))
                .register(JobTransitionKey.of(JobState.RUNNING, DefaultJobEvent.FAIL), JobState.FAILED, transitionLog(JobState.FAILED))
                .register(JobTransitionKey.of(JobState.RUNNING, DefaultJobEvent.COMPLETE), JobState.COMPLETED, transitionLog(JobState.COMPLETED));
    }
    
    private Consumer<Job> transitionLog(@NonNull final JobState destinationState) {
        return job ->
            log.info("Transition compeleted: job {} from state {} to state {}", job.getId(), job.getState(), destinationState);

    }
}
