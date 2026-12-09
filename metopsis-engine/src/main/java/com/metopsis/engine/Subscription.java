package com.metopsis.engine;

/** A registered {@link JobListener}; closing it stops delivery after what is already queued. */
public interface Subscription extends AutoCloseable {

  @Override
  void close();
}
