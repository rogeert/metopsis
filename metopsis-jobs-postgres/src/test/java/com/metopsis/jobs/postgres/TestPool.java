package com.metopsis.jobs.postgres;

import java.io.PrintWriter;
import java.lang.reflect.InvocationHandler;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Proxy;
import java.sql.Connection;
import java.sql.SQLException;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import javax.sql.DataSource;

/**
 * A minimal connection pool for tests, behaving like Hikari where it matters: connections are
 * reused after {@code close()}, are handed out with a configurable auto-commit (Hikari's {@code
 * auto-commit: false}), roll back unfinished work when returned, and are discarded after {@code
 * abort()}. It counts what happened, and can be told to fail its first checkout and then hold
 * further ones back, to model a database that is down while the application starts.
 */
final class TestPool implements DataSource {

  private final DataSource delegate;
  private final boolean autoCommit;
  private final Deque<Connection> idle = new ArrayDeque<>();
  final AtomicInteger created = new AtomicInteger();
  final AtomicInteger aborted = new AtomicInteger();
  private final AtomicBoolean failFirst = new AtomicBoolean();
  private volatile CountDownLatch gate;

  TestPool(DataSource delegate, boolean autoCommit) {
    this.delegate = delegate;
    this.autoCommit = autoCommit;
  }

  /** The first checkout fails; later ones wait until {@code release} is counted down. */
  TestPool downUntil(CountDownLatch release) {
    failFirst.set(true);
    gate = release;
    return this;
  }

  @Override
  public Connection getConnection() throws SQLException {
    if (failFirst.compareAndSet(true, false)) {
      throw new SQLException("database is down");
    }
    CountDownLatch waiting = gate;
    if (waiting != null) {
      try {
        waiting.await();
      } catch (InterruptedException e) {
        Thread.currentThread().interrupt();
        throw new SQLException("interrupted", e);
      }
    }
    Connection real;
    synchronized (idle) {
      real = idle.pollFirst();
    }
    if (real == null) {
      real = delegate.getConnection();
      created.incrementAndGet();
    }
    real.setAutoCommit(autoCommit);
    return proxy(real);
  }

  private Connection proxy(Connection real) {
    AtomicBoolean done = new AtomicBoolean();
    InvocationHandler handler =
        (proxy, method, args) -> {
          switch (method.getName()) {
            case "close" -> {
              if (done.compareAndSet(false, true)) {
                if (!real.getAutoCommit()) {
                  real.rollback();
                }
                synchronized (idle) {
                  idle.addFirst(real);
                }
              }
              return null;
            }
            case "abort" -> {
              if (done.compareAndSet(false, true)) {
                aborted.incrementAndGet();
                real.abort(Runnable::run);
              }
              return null;
            }
            default -> {
              try {
                return method.invoke(real, args);
              } catch (InvocationTargetException e) {
                throw e.getCause();
              }
            }
          }
        };
    return (Connection) Proxy.newProxyInstance(Connection.class.getClassLoader(), new Class<?>[] {Connection.class}, handler);
  }

  @Override
  public Connection getConnection(String username, String password) throws SQLException {
    return getConnection();
  }

  @Override
  public PrintWriter getLogWriter() {
    return null;
  }

  @Override
  public void setLogWriter(PrintWriter out) {}

  @Override
  public void setLoginTimeout(int seconds) {}

  @Override
  public int getLoginTimeout() {
    return 0;
  }

  @Override
  public java.util.logging.Logger getParentLogger() {
    return java.util.logging.Logger.getGlobal();
  }

  @Override
  public <T> T unwrap(Class<T> type) throws SQLException {
    throw new SQLException("not a wrapper");
  }

  @Override
  public boolean isWrapperFor(Class<?> type) {
    return false;
  }
}
