package com.metopsis.engine.task;

/**
 * Executes payloads of one type.
 *
 * <p>Returning normally means success; any exception is a failed attempt (retried according to the
 * job's policy). Handlers must be idempotent: a retry or a resubmitted job runs again from scratch.
 * Write outputs so that a rerun overwrites them.
 */
public interface TaskHandler<P extends TaskPayload> {

  Class<P> payloadType();

  void execute(P payload, TaskContext context) throws Exception;
}
