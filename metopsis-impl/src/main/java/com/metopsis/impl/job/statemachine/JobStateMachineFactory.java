package com.metopsis.impl.job.statemachine;


import com.metopsis.api.job.Job;
import com.metopsis.api.job.JobEvent;
import com.metopsis.api.job.JobState;
import com.metopsis.api.job.statemachine.StateMachineFactory;
import com.metopsis.api.job.statemachine.TransitionConfigurer;

public class JobStateMachineFactory implements StateMachineFactory<Job, JobEvent> {

    private final TransitionConfigurer<Job, JobState, JobEvent> transitionConfigurer;

    public JobStateMachineFactory() {
        this.transitionConfigurer = StateMachineConfiguration.getInstance().transitionConfigurer();
    }

    @Override
    public JobMachineState createStateMachine() {
        return new JobMachineState(this.transitionConfigurer.build());
    }
    
}
