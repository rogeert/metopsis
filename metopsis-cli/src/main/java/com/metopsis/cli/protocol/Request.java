package com.metopsis.cli.protocol;

import java.util.List;

/**
 * What a client can ask the service for.
 *
 * <p>{@link State} and {@link StopService}, with their answers, must stay readable for older and newer versions. So
 * their names and components never change; {@code WireTest} keeps their bytes.
 *
 * @param <A> the answer to it
 */
public sealed interface Request<A extends Answer> {

    /** How the service is. */
    record State() implements Request<Answer.ServiceState> {}

    /**
     * Ends the service.
     *
     * @param stopJobs whether to do it even if jobs haven't finished, and stop them
     */
    record StopService(boolean stopJobs) implements Request<Answer.ServiceStopping> {}

    /** What an input contains. This can take a while. */
    record Probe(String input) implements Request<Answer.Probed> {}

    /** The name an output would get now if the wanted one is taken. The settings say which files are made. */
    record FreeName(List<String> inputs, String output, Settings settings) implements Request<Answer.Name> {

        /** Copies the list. */
        public FreeName {
            inputs = List.copyOf(inputs);
        }
    }

    /** Adds a job. */
    record Submit(NewJob job) implements Request<Answer.Added> {}

    /** All jobs. */
    record Jobs() implements Request<Answer.JobList> {}

    /**
     * Everything about one job.
     *
     * @param run the run of the service that gave out the number
     */
    record Details(String run, long number) implements Request<Answer.JobDetails> {}

    /**
     * Stops one job, or takes it off the list if it hasn't started.
     *
     * @param run the run of the service that gave out the number
     */
    record StopJob(String run, long number) implements Request<Answer.JobsStopping> {}

    /** Takes all finished jobs off the list. Their files stay. */
    record Clear() implements Request<Answer.Cleared> {}

    /** Stops all jobs. */
    record StopAll() implements Request<Answer.JobsStopping> {}
}
