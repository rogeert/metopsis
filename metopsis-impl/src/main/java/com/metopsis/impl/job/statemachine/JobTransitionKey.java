package com.metopsis.impl.job.statemachine;


import com.metopsis.api.job.JobEvent;
import com.metopsis.api.job.JobState;
import com.metopsis.api.job.statemachine.TransitionKey;
import lombok.NonNull;

public class JobTransitionKey extends TransitionKey<JobState, JobEvent> {

    public JobTransitionKey(@NonNull JobState source, @NonNull JobEvent event) {
        super(source, event);
    }

    public static JobTransitionKey of(@NonNull JobState source, @NonNull JobEvent event) {
        return new JobTransitionKey(source, event);
    }
    
}
