-- Persisted job log lines. Cascades with the job, so retention needs no extra statement.
CREATE TABLE metopsis_job_log (
  job_id    uuid NOT NULL REFERENCES metopsis_job (id) ON DELETE CASCADE,
  sequence  bigint NOT NULL,
  at        timestamptz NOT NULL,
  attempt   integer NOT NULL,
  level     text NOT NULL,
  logger    text NOT NULL,
  message   text NOT NULL,
  PRIMARY KEY (job_id, sequence)
);
