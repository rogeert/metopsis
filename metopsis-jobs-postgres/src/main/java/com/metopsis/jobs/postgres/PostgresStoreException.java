package com.metopsis.jobs.postgres;

import com.metopsis.core.MetopsisException;

/** The database refused or failed a store operation (not a lost compare-and-set race). */
public class PostgresStoreException extends MetopsisException {

  public PostgresStoreException(String message, Throwable cause) {
    super(message, cause);
  }
}
