package com.metopsis.server.store;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;

import com.metopsis.engine.store.InMemoryJobStore;
import com.metopsis.engine.store.JobStore;
import javax.sql.DataSource;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIf;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.ApplicationContext;

/** Without a profile the server needs no database, although the PostgreSQL store is on its classpath. */
@SpringBootTest
@EnabledIf("com.metopsis.server.TestSupport#ffmpegAvailable")
class DefaultStoreTest {

  @Autowired ApplicationContext context;
  @Autowired JobStore store;

  @Test
  void startsInMemoryWithoutADataSource() {
    assertInstanceOf(InMemoryJobStore.class, store);
    assertEquals(0, context.getBeanNamesForType(DataSource.class).length);
  }
}
