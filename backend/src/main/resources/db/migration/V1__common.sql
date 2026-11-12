-- Extensions and shared helpers
CREATE EXTENSION IF NOT EXISTS citext;
CREATE EXTENSION IF NOT EXISTS pg_trgm;

CREATE OR REPLACE FUNCTION set_updated_at() RETURNS trigger LANGUAGE plpgsql AS $$
BEGIN
  NEW.updated_at := now();
  RETURN NEW;
END $$;

-- Attaches the updated_at trigger to a table.
CREATE OR REPLACE FUNCTION add_updated_at_trigger(tbl regclass) RETURNS void LANGUAGE plpgsql AS $$
BEGIN
  EXECUTE format('CREATE TRIGGER trg_%s_updated_at BEFORE UPDATE ON %s FOR EACH ROW EXECUTE FUNCTION set_updated_at()',
                 replace(tbl::text, '.', '_'), tbl);
END $$;

CREATE TABLE currency (
  code        char(3) PRIMARY KEY CHECK (code ~ '^[A-Z]{3}$'),
  name        varchar(60) NOT NULL,
  symbol      varchar(8)  NOT NULL,
  active      boolean     NOT NULL DEFAULT true
);
