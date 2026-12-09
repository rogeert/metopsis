package com.metopsis.jobs.postgres;

/**
 * Where the store's schema lives, for whoever applies it. Flyway is deliberately not a dependency
 * of this module (it brings Jackson 2 and no module name); the application points its own Flyway at
 * these:
 *
 * <pre>{@code
 * Flyway.configure().dataSource(ds)
 *     .locations(PostgresSchema.MIGRATIONS)
 *     .table(PostgresSchema.HISTORY_TABLE)
 *     .load().migrate();
 * }</pre>
 *
 * The migrations are plain SQL files named {@code V<n>__<description>.sql}; a DBA can run them
 * with any tool. The folder is not a package path so classpath scanning finds it on the module path
 * and in fat jars alike.
 */
public final class PostgresSchema {

  /** Flyway location of the migrations. */
  public static final String MIGRATIONS = "classpath:META-INF/metopsis/postgres/migration";

  /** Flyway history table: separate from the application's own, so both can migrate one database. */
  public static final String HISTORY_TABLE = "metopsis_schema_history";

  private PostgresSchema() {
    // constants only
  }
}
