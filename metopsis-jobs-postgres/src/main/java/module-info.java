/**
 * PostgreSQL job store. {@code com.metopsis.jobs.postgres.internal} is not exported.
 */
module com.metopsis.jobs.postgres {
  requires transitive com.metopsis.jobs.spec;
  requires transitive java.sql;
  requires org.postgresql.jdbc;
  requires org.slf4j;

  exports com.metopsis.jobs.postgres;
}
