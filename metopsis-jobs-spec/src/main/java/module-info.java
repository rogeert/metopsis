/** Job files: YAML in, job graphs out; plus the JSON payload codec for persistent stores. */
module com.metopsis.jobs.spec {
  requires transitive com.metopsis.jobs;
  requires org.snakeyaml.engine.v2;

  exports com.metopsis.jobs.spec;
  exports com.metopsis.jobs.spec.codec;
}
