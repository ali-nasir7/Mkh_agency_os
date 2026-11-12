CREATE TABLE employee_profile (
  user_id            uuid PRIMARY KEY REFERENCES app_user(id),
  employee_code      varchar(20) NOT NULL UNIQUE,
  designation        varchar(80) NOT NULL,
  department_id      uuid REFERENCES department(id),
  joining_date       date,
  employment_status  varchar(20) NOT NULL DEFAULT 'ACTIVE' CHECK (employment_status IN ('ACTIVE','ON_LEAVE','RESIGNED','TERMINATED')),
  employment_type    varchar(20) NOT NULL DEFAULT 'FULL_TIME' CHECK (employment_type IN ('FULL_TIME','PART_TIME','CONTRACT','INTERN')),
  notes              text,
  version            int NOT NULL DEFAULT 0,
  created_at         timestamptz NOT NULL DEFAULT now(),
  updated_at         timestamptz NOT NULL DEFAULT now()
);
SELECT add_updated_at_trigger('employee_profile');

CREATE TABLE growth_partner_profile (
  user_id       uuid PRIMARY KEY REFERENCES app_user(id),
  partner_code  varchar(20) NOT NULL UNIQUE,
  company_name  varchar(160),
  country       varchar(80),
  city          varchar(80),
  notes         text,
  version       int NOT NULL DEFAULT 0,
  created_at    timestamptz NOT NULL DEFAULT now(),
  updated_at    timestamptz NOT NULL DEFAULT now()
);
SELECT add_updated_at_trigger('growth_partner_profile');

CREATE TABLE service_category (
  id          uuid PRIMARY KEY DEFAULT gen_random_uuid(),
  name        varchar(80) NOT NULL UNIQUE,
  icon_key    varchar(30) NOT NULL DEFAULT 'monitor',
  sort_order  int NOT NULL DEFAULT 0,
  active      boolean NOT NULL DEFAULT true
);

CREATE TABLE service (
  id                uuid PRIMARY KEY DEFAULT gen_random_uuid(),
  category_id       uuid NOT NULL REFERENCES service_category(id),
  name              varchar(120) NOT NULL,
  description       text,
  pricing_model     varchar(20) NOT NULL CHECK (pricing_model IN ('ONE_TIME','MONTHLY_RETAINER','CUSTOM_QUOTE')),
  base_price        numeric(19,2) CHECK (base_price >= 0),
  currency          char(3) REFERENCES currency(code),
  default_tax_rate  numeric(5,2) CHECK (default_tax_rate BETWEEN 0 AND 100),
  active            boolean NOT NULL DEFAULT true,
  sort_order        int NOT NULL DEFAULT 0,
  version           int NOT NULL DEFAULT 0,
  created_at        timestamptz NOT NULL DEFAULT now(),
  updated_at        timestamptz NOT NULL DEFAULT now(),
  UNIQUE (category_id, name),
  CONSTRAINT chk_service_price CHECK (pricing_model = 'CUSTOM_QUOTE' OR (base_price IS NOT NULL AND currency IS NOT NULL))
);
SELECT add_updated_at_trigger('service');

CREATE TABLE service_package (
  id              uuid PRIMARY KEY DEFAULT gen_random_uuid(),
  service_id      uuid NOT NULL REFERENCES service(id),
  name            varchar(120) NOT NULL,
  description     text,
  features        jsonb NOT NULL DEFAULT '[]'::jsonb CHECK (jsonb_typeof(features) = 'array'),
  price           numeric(19,2) NOT NULL CHECK (price >= 0),
  currency        char(3) NOT NULL REFERENCES currency(code),
  billing_type    varchar(20) NOT NULL CHECK (billing_type IN ('ONE_TIME','MONTHLY')),
  duration_value  int CHECK (duration_value > 0),
  duration_unit   varchar(10) CHECK (duration_unit IN ('DAYS','WEEKS','MONTHS')),
  sort_order      int NOT NULL DEFAULT 0,
  active          boolean NOT NULL DEFAULT true,
  version         int NOT NULL DEFAULT 0,
  created_at      timestamptz NOT NULL DEFAULT now(),
  updated_at      timestamptz NOT NULL DEFAULT now(),
  UNIQUE (service_id, name)
);
SELECT add_updated_at_trigger('service_package');
