package com.metopsis.spring.boot;

import com.metopsis.jobs.postgres.PostgresSchema;
import javax.sql.DataSource;
import org.flywaydb.core.Flyway;

/**
 * Applies the PostgreSQL store's schema. Isolated in its own class so Flyway is only loaded when
 * migrating: it is an optional dependency.
 */
final class FlywayMigration {

  private FlywayMigration() {}

  static void migrate(DataSource dataSource) {
    Flyway.configure()
        .dataSource(dataSource)
        .locations(PostgresSchema.MIGRATIONS)
        .table(PostgresSchema.HISTORY_TABLE)
        .load()
        .migrate();
  }
}
