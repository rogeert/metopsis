/**
 * Media recipes on top of metopsis-core: encoding ladders, hardware profiles and HLS packaging
 * plans. A plan is a list of steps (FFmpeg commands and files to write) with dependencies, so the
 * same plan runs sequentially through {@code HlsPackager} or as a DAG in metopsis-jobs.
 */
module com.metopsis.media {
  requires transitive com.metopsis.core;
  requires transitive com.metopsis.hls;
  requires org.slf4j;

  exports com.metopsis.media;
  exports com.metopsis.media.extract;
  exports com.metopsis.media.hardware;
  exports com.metopsis.media.ladder;
  exports com.metopsis.media.packaging;
}
