package com.metopsis.engine;

/** Is told about every job of an engine. See {@link JobEngine#addListener(JobListener)}. */
@FunctionalInterface
public interface JobListener {

    /**
     * Called when a job was submitted, changed its state or made progress, or when a job that it needs has completed.
     * The calls come one after another, on a thread that is only for this listener, so it may take its time and use the
     * engine.
     *
     * @param job how the job was at that moment
     */
    void changed(JobSnapshot job);
}
