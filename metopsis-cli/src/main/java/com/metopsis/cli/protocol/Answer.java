package com.metopsis.cli.protocol;

import com.metopsis.engine.JobState;
import java.util.List;

/** What the service answers. */
public sealed interface Answer {

    /**
     * How the service is.
     *
     * @param stopping whether it is ending and takes no more jobs
     * @param maxRunning how many jobs run at once
     */
    record ServiceState(
            boolean stopping, int running, int waiting, int finished, int maxRunning, String ffmpegVersion)
            implements Answer {}

    /**
     * The service is ending.
     *
     * @param jobs how many jobs it stops for that
     */
    record ServiceStopping(int jobs) implements Answer {}

    /** What an input contains. */
    record Probed(MediaSummary media) implements Answer {}

    /** The name an output would get. */
    record Name(String output) implements Answer {}

    /**
     * The job was added.
     *
     * @param output the file it makes, which can have another name than the wanted one
     */
    record Added(long number, String output, JobState state) implements Answer {}

    /**
     * All jobs, in the order in which they were added.
     *
     * @param run the run of the service that gave out the numbers
     * @param unfinishedFiles the full paths of the files that are being written now
     */
    record JobList(String run, List<JobRow> jobs, List<String> unfinishedFiles) implements Answer {

        /** Copies the lists. */
        public JobList {
            jobs = List.copyOf(jobs);
            unfinishedFiles = List.copyOf(unfinishedFiles);
        }
    }

    /**
     * Everything about one job.
     *
     * @param errors what FFmpeg reported
     */
    record JobDetails(JobRow row, String input, String output, Settings settings, List<String> errors)
            implements Answer {

        /** Copies the list. */
        public JobDetails {
            errors = List.copyOf(errors);
        }
    }

    /**
     * Jobs are ending.
     *
     * @param stopping how many are finishing their files
     * @param cancelled how many had not started
     */
    record JobsStopping(int stopping, int cancelled) implements Answer {}

    /** The service didn't do it. */
    record Refused(Refusal reason, String detail) implements Answer {}
}
