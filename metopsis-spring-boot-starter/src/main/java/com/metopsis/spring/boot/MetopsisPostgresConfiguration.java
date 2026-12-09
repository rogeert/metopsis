package com.metopsis.spring.boot;

import com.metopsis.jobs.EngineConfig;
import com.metopsis.jobs.postgres.PostgresJobLogStore;
import com.metopsis.jobs.postgres.PostgresJobStore;
import com.metopsis.jobs.postgres.PostgresStoreOptions;
import com.metopsis.jobs.spec.codec.PayloadCodec;
import com.metopsis.jobs.store.JobLogStore;
import com.metopsis.jobs.store.JobStore;
import javax.sql.DataSource;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnClass;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.autoconfigure.condition.ConditionalOnSingleCandidate;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.util.ClassUtils;

/**
 * The PostgreSQL job store ({@code metopsis.store.type=postgres}) on the application's {@link
 * DataSource}, which Spring Boot's own auto-configuration (or the application) provides.
 * Misconfiguration fails startup with a message naming the property.
 *
 * <p>The store holds one pooled connection for its change feed (LISTEN): size the pool for it, and do
 * not use a transaction-mode pooler (PgBouncer) between this node and the database.
 */
@AutoConfiguration(afterName = "org.springframework.boot.jdbc.autoconfigure.DataSourceAutoConfiguration")
@ConditionalOnClass(PostgresJobStore.class)
@ConditionalOnProperty(prefix = "metopsis.store", name = "type", havingValue = "postgres")
@EnableConfigurationProperties(MetopsisProperties.class)
public class MetopsisPostgresConfiguration {

  private static final Logger LOG = LoggerFactory.getLogger(MetopsisPostgresConfiguration.class);

  public MetopsisPostgresConfiguration() {}

  /** Closed with the context after the engine, which depends on it. */
  @Bean(destroyMethod = "close")
  @ConditionalOnMissingBean(JobStore.class)
  @ConditionalOnSingleCandidate(DataSource.class)
  public PostgresJobStore metopsisPostgresJobStore(
      MetopsisProperties properties, DataSource dataSource, PayloadCodec codec) {
    // the DataSource is a direct dependency, so Spring destroys it after this store
    if (properties.store().postgres().migrate()) {
      if (!ClassUtils.isPresent("org.flywaydb.core.Flyway", getClass().getClassLoader())) {
        throw new IllegalStateException(
            "metopsis.store.postgres.migrate=true needs flyway-core and flyway-database-postgresql on the"
                + " classpath; add them, or set it to false and apply the migrations of metopsis-jobs-postgres"
                + " yourself");
      }
      LOG.info("Applying the job store schema (history table metopsis_schema_history)");
      FlywayMigration.migrate(dataSource);
    }
    String workerId =
        properties.engine().workerId() != null ? properties.engine().workerId() : EngineConfig.defaults().workerId();
    try {
      return PostgresJobStore.start(dataSource, codec, PostgresStoreOptions.defaults(workerId));
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
      throw new IllegalStateException("Interrupted while starting the PostgreSQL job store", e);
    }
  }

  @Bean
  @ConditionalOnBean(PostgresJobStore.class)
  @ConditionalOnMissingBean(ChangeFeedStatus.class)
  public ChangeFeedStatus metopsisChangeFeedStatus(PostgresJobStore store) {
    return store::changeFeedDisconnectedSince;
  }

  @Bean
  @ConditionalOnMissingBean(JobLogStore.class)
  @ConditionalOnProperty(prefix = "metopsis.logs", name = "persist", havingValue = "true")
  @ConditionalOnSingleCandidate(DataSource.class)
  public PostgresJobLogStore metopsisPostgresJobLogStore(DataSource dataSource) {
    return new PostgresJobLogStore(dataSource);
  }
}
