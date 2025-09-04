package com.metopsis.impl.job.statemachine;


import com.metopsis.api.job.Job;
import com.metopsis.api.job.JobEvent;
import com.metopsis.api.job.JobState;
import com.metopsis.api.job.statemachine.Transition;

import java.util.List;
import java.util.function.Consumer;

public class JobTransition extends Transition<Job, JobState, JobEvent> {

    public JobTransition(JobState source, JobEvent event, JobState destination,
                         List<Consumer<Job>> preTransactionActions, List<Consumer<Job>> postTransactionActions) {
        super(source, event, destination, preTransactionActions, postTransactionActions);
    }
    
}
