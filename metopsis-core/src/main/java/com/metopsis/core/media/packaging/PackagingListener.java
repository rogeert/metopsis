package com.metopsis.core.media.packaging;

import com.metopsis.core.execution.Progress;

/** Observes {@link HlsPackager}. Same threading contract as core listeners: return quickly. */
public interface PackagingListener {

  PackagingListener NONE = new PackagingListener() {};

  default void stepStarted(PackagingStep step) {}

  default void progress(PackagingStep.Encode step, Progress progress) {}

  default void stepFinished(PackagingStep step) {}
}
