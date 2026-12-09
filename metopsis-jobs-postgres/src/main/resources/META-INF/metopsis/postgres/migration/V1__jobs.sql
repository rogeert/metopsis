-- Metopsis job store (PostgreSQL). Durations are ISO-8601 text (java.time.Duration).
CREATE TABLE metopsis_job (
  id                   uuid PRIMARY KEY,
  group_name           text,
  name                 text NOT NULL,
  payload_type         text NOT NULL,
  payload              jsonb NOT NULL,
  priority             integer NOT NULL,
  pool                 text NOT NULL,
  retry_max_attempts   integer NOT NULL,
  retry_initial_backoff text NOT NULL,
  retry_multiplier     double precision NOT NULL,
  retry_max_backoff    text NOT NULL,
  timeout              text,
  labels               jsonb NOT NULL DEFAULT '{}',
  start_at             timestamptz,
  depends_on           uuid[] NOT NULL DEFAULT '{}',
  status               text NOT NULL CHECK (status IN
                         ('WAITING', 'QUEUED', 'RUNNING', 'SUCCEEDED', 'FAILED', 'CANCELLED', 'SKIPPED')),
  attempt              integer NOT NULL,
  version              bigint NOT NULL,
  cancel_requested     boolean NOT NULL,
  created_at           timestamptz NOT NULL,
  updated_at           timestamptz NOT NULL,
  queued_at            timestamptz,
  started_at           timestamptz,
  finished_at          timestamptz,
  not_before           timestamptz,
  worker               text,
  lease_until          timestamptz,
  error                text,
  progress_percent     double precision,
  progress_detail      text,
  -- set by the database clock on every write: the watermark a worker resyncs from after its
  -- change feed was disconnected
  changed_at           timestamptz NOT NULL DEFAULT now()
);

CREATE INDEX metopsis_job_listing ON metopsis_job (created_at DESC, id DESC);
CREATE INDEX metopsis_job_group_listing ON metopsis_job (group_name, created_at DESC, id DESC);
CREATE INDEX metopsis_job_claim ON metopsis_job (pool, priority DESC, queued_at) WHERE status = 'QUEUED';
CREATE INDEX metopsis_job_lease ON metopsis_job (lease_until) WHERE status = 'RUNNING';
CREATE INDEX metopsis_job_finished ON metopsis_job (finished_at)
  WHERE status IN ('SUCCEEDED', 'FAILED', 'CANCELLED', 'SKIPPED');
CREATE INDEX metopsis_job_depends_on ON metopsis_job USING gin (depends_on);
CREATE INDEX metopsis_job_labels ON metopsis_job USING gin (labels jsonb_path_ops);
CREATE INDEX metopsis_job_changed ON metopsis_job (changed_at);

CREATE FUNCTION metopsis_job_touch() RETURNS trigger AS $$
BEGIN
  NEW.changed_at := clock_timestamp();
  RETURN NEW;
END;
$$ LANGUAGE plpgsql;

CREATE TRIGGER metopsis_job_touch BEFORE INSERT OR UPDATE ON metopsis_job
  FOR EACH ROW EXECUTE FUNCTION metopsis_job_touch();

-- the payload is "id:version": listeners re-read the row, so a burst of writes coalesces
CREATE FUNCTION metopsis_job_notify() RETURNS trigger AS $$
BEGIN
  PERFORM pg_notify('metopsis_job', NEW.id::text || ':' || NEW.version::text);
  RETURN NULL;
END;
$$ LANGUAGE plpgsql;

CREATE TRIGGER metopsis_job_notify AFTER INSERT OR UPDATE ON metopsis_job
  FOR EACH ROW EXECUTE FUNCTION metopsis_job_notify();
