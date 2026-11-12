CREATE TABLE project (
  id                      uuid PRIMARY KEY DEFAULT gen_random_uuid(),
  project_code            varchar(20) NOT NULL UNIQUE,
  client_id               uuid NOT NULL REFERENCES client(id),
  service_id              uuid REFERENCES service(id),
  name                    varchar(160) NOT NULL,
  description             text,
  project_manager_id      uuid REFERENCES app_user(id),
  start_date              date,
  expected_delivery_date  date,
  actual_completion_date  date,
  budget                  numeric(19,2) CHECK (budget >= 0),
  budget_currency         char(3) REFERENCES currency(code),
  status                  varchar(20) NOT NULL DEFAULT 'PLANNING' CHECK (status IN ('PLANNING','ACTIVE','ON_HOLD','IN_REVIEW','COMPLETED','CANCELLED')),
  priority                varchar(10) NOT NULL DEFAULT 'MEDIUM' CHECK (priority IN ('LOW','MEDIUM','HIGH','URGENT')),
  progress_percent        smallint NOT NULL DEFAULT 0 CHECK (progress_percent BETWEEN 0 AND 100),
  internal_notes          text,
  source_quotation_id     uuid REFERENCES quotation(id),
  created_by              uuid REFERENCES app_user(id),
  version                 int NOT NULL DEFAULT 0,
  created_at              timestamptz NOT NULL DEFAULT now(),
  updated_at              timestamptz NOT NULL DEFAULT now(),
  CONSTRAINT chk_project_budget_currency CHECK (budget IS NULL OR budget_currency IS NOT NULL),
  CONSTRAINT chk_project_dates CHECK (expected_delivery_date IS NULL OR start_date IS NULL OR expected_delivery_date >= start_date),
  CONSTRAINT chk_project_completed CHECK (status <> 'COMPLETED' OR actual_completion_date IS NOT NULL)
);
CREATE INDEX idx_project_status ON project (status);
CREATE INDEX idx_project_client ON project (client_id);
CREATE INDEX idx_project_name_trgm ON project USING gin (name gin_trgm_ops);
SELECT add_updated_at_trigger('project');

CREATE TABLE project_member (
  project_id    uuid NOT NULL REFERENCES project(id) ON DELETE CASCADE,
  user_id       uuid NOT NULL REFERENCES app_user(id),
  project_role  varchar(10) NOT NULL DEFAULT 'MEMBER' CHECK (project_role IN ('MANAGER','MEMBER')),
  added_by      uuid REFERENCES app_user(id),
  added_at      timestamptz NOT NULL DEFAULT now(),
  PRIMARY KEY (project_id, user_id)
);
CREATE INDEX idx_project_member_user ON project_member (user_id);

CREATE TABLE milestone (
  id            uuid PRIMARY KEY DEFAULT gen_random_uuid(),
  project_id    uuid NOT NULL REFERENCES project(id) ON DELETE CASCADE,
  title         varchar(160) NOT NULL,
  description   text,
  due_date      date,
  status        varchar(12) NOT NULL DEFAULT 'OPEN' CHECK (status IN ('OPEN','DONE','CANCELLED')),
  completed_at  timestamptz,
  sort_order    int NOT NULL DEFAULT 0,
  created_at    timestamptz NOT NULL DEFAULT now(),
  updated_at    timestamptz NOT NULL DEFAULT now()
);
SELECT add_updated_at_trigger('milestone');

CREATE TABLE project_comment (
  id          uuid PRIMARY KEY DEFAULT gen_random_uuid(),
  project_id  uuid NOT NULL REFERENCES project(id) ON DELETE CASCADE,
  author_id   uuid NOT NULL REFERENCES app_user(id),
  body        text NOT NULL CHECK (length(body) BETWEEN 1 AND 10000),
  created_at  timestamptz NOT NULL DEFAULT now(),
  edited_at   timestamptz
);
CREATE INDEX idx_project_comment ON project_comment (project_id, created_at DESC);

CREATE TABLE project_deliverable (
  id            uuid PRIMARY KEY DEFAULT gen_random_uuid(),
  project_id    uuid NOT NULL REFERENCES project(id) ON DELETE CASCADE,
  milestone_id  uuid REFERENCES milestone(id),
  file_id       uuid NOT NULL REFERENCES uploaded_file(id),
  title         varchar(160) NOT NULL,
  version_no    int NOT NULL DEFAULT 1 CHECK (version_no > 0),
  status        varchar(20) NOT NULL DEFAULT 'SUBMITTED' CHECK (status IN ('SUBMITTED','APPROVED','CHANGES_REQUESTED')),
  submitted_by  uuid NOT NULL REFERENCES app_user(id),
  submitted_at  timestamptz NOT NULL DEFAULT now(),
  reviewed_by   uuid REFERENCES app_user(id),
  reviewed_at   timestamptz,
  review_note   varchar(1000)
);
CREATE INDEX idx_deliverable_project ON project_deliverable (project_id, submitted_at DESC);

CREATE TABLE project_status_history (
  id           uuid PRIMARY KEY DEFAULT gen_random_uuid(),
  project_id   uuid NOT NULL REFERENCES project(id) ON DELETE CASCADE,
  from_status  varchar(20),
  to_status    varchar(20) NOT NULL,
  changed_by   uuid REFERENCES app_user(id),
  changed_at   timestamptz NOT NULL DEFAULT now(),
  note         varchar(300)
);

CREATE TABLE task (
  id              uuid PRIMARY KEY DEFAULT gen_random_uuid(),
  project_id      uuid NOT NULL REFERENCES project(id) ON DELETE CASCADE,
  milestone_id    uuid REFERENCES milestone(id),
  title           varchar(200) NOT NULL,
  description     text,
  assignee_id     uuid REFERENCES app_user(id),
  priority        varchar(10) NOT NULL DEFAULT 'MEDIUM' CHECK (priority IN ('LOW','MEDIUM','HIGH','URGENT')),
  status          varchar(20) NOT NULL DEFAULT 'TODO' CHECK (status IN ('TODO','IN_PROGRESS','IN_REVIEW','DONE','BLOCKED')),
  due_date        date,
  created_by      uuid NOT NULL REFERENCES app_user(id),
  completed_at    timestamptz,
  blocked_reason  varchar(300),
  sort_order      int NOT NULL DEFAULT 0,
  version         int NOT NULL DEFAULT 0,
  created_at      timestamptz NOT NULL DEFAULT now(),
  updated_at      timestamptz NOT NULL DEFAULT now(),
  CONSTRAINT chk_task_done CHECK ((status = 'DONE') = (completed_at IS NOT NULL)),
  CONSTRAINT chk_task_blocked CHECK (status <> 'BLOCKED' OR blocked_reason IS NOT NULL)
);
CREATE INDEX idx_task_assignee ON task (assignee_id, status, due_date);
CREATE INDEX idx_task_project ON task (project_id, status);
SELECT add_updated_at_trigger('task');

CREATE TABLE task_dependency (
  task_id             uuid NOT NULL REFERENCES task(id) ON DELETE CASCADE,
  depends_on_task_id  uuid NOT NULL REFERENCES task(id) ON DELETE CASCADE,
  PRIMARY KEY (task_id, depends_on_task_id),
  CHECK (task_id <> depends_on_task_id)
);

CREATE TABLE task_comment (
  id          uuid PRIMARY KEY DEFAULT gen_random_uuid(),
  task_id     uuid NOT NULL REFERENCES task(id) ON DELETE CASCADE,
  author_id   uuid NOT NULL REFERENCES app_user(id),
  body        text NOT NULL CHECK (length(body) BETWEEN 1 AND 10000),
  created_at  timestamptz NOT NULL DEFAULT now(),
  edited_at   timestamptz
);
CREATE INDEX idx_task_comment ON task_comment (task_id, created_at);

CREATE TABLE task_attachment (
  task_id  uuid NOT NULL REFERENCES task(id) ON DELETE CASCADE,
  file_id  uuid NOT NULL REFERENCES uploaded_file(id),
  PRIMARY KEY (task_id, file_id)
);

CREATE TABLE task_status_history (
  id           uuid PRIMARY KEY DEFAULT gen_random_uuid(),
  task_id      uuid NOT NULL REFERENCES task(id) ON DELETE CASCADE,
  from_status  varchar(20),
  to_status    varchar(20) NOT NULL,
  changed_by   uuid REFERENCES app_user(id),
  changed_at   timestamptz NOT NULL DEFAULT now()
);
