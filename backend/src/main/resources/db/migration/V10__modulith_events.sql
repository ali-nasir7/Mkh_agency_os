-- Spring Modulith event publication registry (JPA starter). Created here because Flyway owns the schema.
-- Column set to be re-checked against the Modulith 2.1 JDBC schema at the first online build.
CREATE TABLE IF NOT EXISTS event_publication (
  id                     uuid PRIMARY KEY,
  listener_id            text NOT NULL,
  event_type             text NOT NULL,
  serialized_event       text NOT NULL,
  publication_date       timestamptz NOT NULL,
  completion_date        timestamptz,
  status                 text,
  completion_attempts    int,
  last_resubmission_date timestamptz
);
CREATE INDEX IF NOT EXISTS idx_event_publication_incomplete ON event_publication (completion_date) WHERE completion_date IS NULL;
