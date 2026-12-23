package com.metopsis.cli.protocol;

import com.metopsis.cli.protocol.JobStatus;
import java.util.List;
import java.util.Optional;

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
     * @param output its output, which can have another name than the wanted one
     * @param outputs the files or the folder it makes. For several pictures, these are others than the output
     */
    record Added(long number, String output, List<String> outputs, JobStatus state) implements Answer {

        /** Copies the list. */
        public Added {
            outputs = List.copyOf(outputs);
        }
    }

    /**
     * All jobs, in the order in which they were added.
     *
     * @param run the run of the service that gave out the numbers
     * @param unfinishedFiles the full paths of the files that are being written now
     * @param interrupted how many jobs were interrupted when the service before this one ended
     * @param damagedList where the saved list was put because it was damaged; empty if it wasn't
     * @param isSaved whether the list could be saved the last time; if not, no job starts
     */
    record JobList(
            String run,
            List<JobRow> jobs,
            List<String> unfinishedFiles,
            int interrupted,
            Optional<String> damagedList,
            boolean isSaved)
            implements Answer {

        /** Copies the lists. */
        public JobList {
            jobs = List.copyOf(jobs);
            unfinishedFiles = List.copyOf(unfinishedFiles);
        }
    }

    /**
     * Everything about one job.
     *
     * @param output the output that was wanted, or the numbered name it got
     * @param outputs the files or the folder it makes. For several pictures, these are others than the output
     * @param errors what FFmpeg reported
     * @param writer who may still be writing the output although the job isn't running
     */
    record JobDetails(
            JobRow row,
            List<String> inputs,
            String output,
            List<String> outputs,
            Settings settings,
            List<String> errors,
            Writer writer)
            implements Answer {

        /** Copies the lists. */
        public JobDetails {
            inputs = List.copyOf(inputs);
            outputs = List.copyOf(outputs);
            errors = List.copyOf(errors);
        }
    }

    /**
     * Jobs are ending.
     *
     * @param stopping how many are finishing their files
     * @param cancelled how many had not started
     * @param isSaved whether that could be saved; if not, cancelled jobs may come back after a restart
     */
    record JobsStopping(int stopping, int cancelled, boolean isSaved) implements Answer {}

    /**
     * Finished jobs were taken off the list.
     *
     * @param jobs how many
     * @param kept how many stay, because an FFmpeg is still writing their files
     * @param isSaved whether that could be saved; if not, they may come back after a restart
     */
    record Cleared(int jobs, int kept, boolean isSaved) implements Answer {}

    /** The service didn't do it. */
    record Refused(Refusal reason, String detail) implements Answer {}
}
