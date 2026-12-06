/**
 * Metopsis core: a typed, immutable model of FFmpeg command lines, a process runner with
 * deterministic termination and structured progress, and an FFprobe client.
 *
 * <p>Packages under {@code com.metopsis.core.internal} are implementation details and are not
 * exported.
 */
module com.metopsis.core {
  requires org.slf4j;

  exports com.metopsis.core;
  exports com.metopsis.core.command;
  exports com.metopsis.core.filter;
  exports com.metopsis.core.execution;
  exports com.metopsis.core.probe;
}
