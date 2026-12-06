/**
 * Metopsis job engine.
 *
 * <ul>
 *   <li>{@code com.metopsis.jobs}: engine API, job model, events
 *   <li>{@code com.metopsis.jobs.task}: task payloads and handlers (FFmpeg and file writes built in)
 *   <li>{@code com.metopsis.jobs.store}: the store SPI and the in-memory store
 *   <li>{@code com.metopsis.jobs.media}: turning an HLS plan into a job graph
 * </ul>
 */
module com.metopsis.jobs {
  requires transitive com.metopsis.media;
  requires org.slf4j;

  exports com.metopsis.jobs;
  exports com.metopsis.jobs.task;
  exports com.metopsis.jobs.store;
  exports com.metopsis.jobs.media;
}
