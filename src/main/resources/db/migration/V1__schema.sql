-- BrightSmile backend: PostgreSQL schema (PostgreSQL 15+, DigitalOcean Managed PostgreSQL)
-- One database, shared tables, every clinic-owned row carries organization_id.
-- Money is stored in paise (BIGINT), times as TIMESTAMPTZ.

CREATE EXTENSION IF NOT EXISTS btree_gist;   -- for the no-double-booking constraint
CREATE EXTENSION IF NOT EXISTS citext;       -- case-insensitive emails

-- ───────────────────────── Enums ─────────────────────────
CREATE TYPE staff_role         AS ENUM ('owner', 'doctor', 'receptionist', 'assistant');
CREATE TYPE gender_type        AS ENUM ('female', 'male', 'other', 'undisclosed');
CREATE TYPE alert_type         AS ENUM ('allergy', 'condition', 'medication', 'other');
CREATE TYPE appointment_status AS ENUM ('scheduled', 'checked_in', 'in_chair', 'completed', 'no_show', 'cancelled');
CREATE TYPE visit_type         AS ENUM ('first_visit', 'follow_up');
CREATE TYPE booking_source     AS ENUM ('patient_app', 'doctor_app', 'walk_in', 'phone');
CREATE TYPE plan_status        AS ENUM ('active', 'completed', 'cancelled');
CREATE TYPE invoice_state      AS ENUM ('draft', 'issued', 'void');
CREATE TYPE payment_method     AS ENUM ('upi', 'card', 'cash', 'insurance');
CREATE TYPE payment_kind       AS ENUM ('payment', 'refund');
CREATE TYPE doctor_type        AS ENUM ('owner', 'associate', 'junior', 'consultant');
CREATE TYPE payout_basis       AS ENUM ('percent_of_collection', 'fixed_per_visit', 'salaried');

-- ───────────────────────── Tenancy ─────────────────────────
-- A tenant = one practice/brand (e.g. "BrightSmile Dental Care"). It can own many clinics and doctors.
CREATE TABLE organizations (
    id          UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    slug        TEXT NOT NULL UNIQUE,                 -- "brightsmile"; the app picks its tenant by this
    name        TEXT NOT NULL,
    branding    JSONB NOT NULL DEFAULT '{}'::jsonb,   -- app name, colours, logo URL: drives the white-label frontend
    timezone    TEXT NOT NULL DEFAULT 'Asia/Kolkata',
    currency    CHAR(3) NOT NULL DEFAULT 'INR',
    is_active   BOOLEAN NOT NULL DEFAULT TRUE,
    created_at  TIMESTAMPTZ NOT NULL DEFAULT now()
);

CREATE TABLE clinics (
    id               UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    organization_id  UUID NOT NULL REFERENCES organizations(id),
    name             TEXT NOT NULL,
    address_line     TEXT NOT NULL,
    city             TEXT NOT NULL,
    pincode          TEXT,
    phone            TEXT,
    latitude         NUMERIC(9,6),
    longitude        NUMERIC(9,6),
    timezone         TEXT NOT NULL DEFAULT 'Asia/Kolkata',
    is_active        BOOLEAN NOT NULL DEFAULT TRUE,
    created_at       TIMESTAMPTZ NOT NULL DEFAULT now(),
    UNIQUE (organization_id, id)
);

-- Opening hours shown to patients. Several rows per weekday allow a lunch break.
CREATE TABLE clinic_hours (
    id         UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    clinic_id  UUID NOT NULL REFERENCES clinics(id) ON DELETE CASCADE,
    weekday    SMALLINT NOT NULL CHECK (weekday BETWEEN 1 AND 7),   -- ISO: 1 = Monday, 7 = Sunday
    opens_at   TIME NOT NULL,
    closes_at  TIME NOT NULL CHECK (closes_at > opens_at)
);

CREATE TABLE clinic_closures (
    clinic_id  UUID NOT NULL REFERENCES clinics(id) ON DELETE CASCADE,
    closed_on  DATE NOT NULL,
    reason     TEXT,
    PRIMARY KEY (clinic_id, closed_on)
);

CREATE TABLE chairs (
    id         UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    clinic_id  UUID NOT NULL REFERENCES clinics(id) ON DELETE CASCADE,
    name       TEXT NOT NULL,                  -- "Chair 1"
    is_active  BOOLEAN NOT NULL DEFAULT TRUE,
    UNIQUE (clinic_id, name)
);

-- ───────────────────────── Staff (doctor app) ─────────────────────────
-- A person who signs in to the doctor app. Global, because one person can work for several practices.
CREATE TABLE staff_users (
    id             UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    phone          TEXT NOT NULL UNIQUE,
    email          CITEXT UNIQUE,
    full_name      TEXT NOT NULL,
    pin_hash       TEXT,                         -- quick-unlock PIN (hashed); main login via OTP
    is_active      BOOLEAN NOT NULL DEFAULT TRUE,
    last_login_at  TIMESTAMPTZ,
    created_at     TIMESTAMPTZ NOT NULL DEFAULT now()
);

CREATE TABLE memberships (
    organization_id  UUID NOT NULL REFERENCES organizations(id),
    staff_user_id    UUID NOT NULL REFERENCES staff_users(id),
    role             staff_role NOT NULL,
    created_at       TIMESTAMPTZ NOT NULL DEFAULT now(),
    PRIMARY KEY (organization_id, staff_user_id)
);

CREATE TABLE doctors (
    id                    UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    organization_id       UUID NOT NULL REFERENCES organizations(id),
    staff_user_id         UUID REFERENCES staff_users(id),
    display_name          TEXT NOT NULL,         -- "Dr. Ananya Kulkarni"
    doctor_type           doctor_type NOT NULL DEFAULT 'owner',
    supervisor_doctor_id  UUID REFERENCES doctors(id),   -- junior works under this doctor
    calendar_color        TEXT,                  -- colour of this doctor's column in the schedule
    qualifications        TEXT,                  -- "BDS, MDS (Prosthodontics)"
    specialty             TEXT,
    registration_number   TEXT,                  -- dental council registration
    experience_years      SMALLINT,
    bio                   TEXT,
    photo_url             TEXT,
    is_active             BOOLEAN NOT NULL DEFAULT TRUE,
    created_at            TIMESTAMPTZ NOT NULL DEFAULT now(),
    UNIQUE (organization_id, id)
);

-- Weekly sessions: which doctor works at which clinic, on which chair, when.
-- A visiting consultant gets e.g. only "Saturday 10:00-14:00, Chair 2". Slots are generated from these rows.
CREATE TABLE doctor_availability (
    id            UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    doctor_id     UUID NOT NULL REFERENCES doctors(id) ON DELETE CASCADE,
    clinic_id     UUID NOT NULL REFERENCES clinics(id) ON DELETE CASCADE,
    chair_id      UUID REFERENCES chairs(id),    -- default chair for this session
    weekday       SMALLINT NOT NULL CHECK (weekday BETWEEN 1 AND 7),
    starts_at     TIME NOT NULL,
    ends_at       TIME NOT NULL CHECK (ends_at > starts_at),
    slot_minutes  SMALLINT NOT NULL DEFAULT 30 CHECK (slot_minutes > 0),
    valid_from    DATE NOT NULL DEFAULT current_date,
    valid_until   DATE,
    -- Two doctors can't be given the same chair in overlapping weekly sessions.
    CONSTRAINT no_chair_session_overlap EXCLUDE USING gist (
        chair_id WITH =, weekday WITH =,
        tsrange(DATE '2000-01-01' + starts_at, DATE '2000-01-01' + ends_at) WITH &&
    ) WHERE (chair_id IS NOT NULL AND valid_until IS NULL),
    -- A doctor can't be in two sessions at once.
    CONSTRAINT no_doctor_session_overlap EXCLUDE USING gist (
        doctor_id WITH =, weekday WITH =,
        tsrange(DATE '2000-01-01' + starts_at, DATE '2000-01-01' + ends_at) WITH &&
    ) WHERE (valid_until IS NULL)
);

-- One-off sessions outside the weekly pattern (a consultant's extra visit day).
CREATE TABLE doctor_extra_sessions (
    id         UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    doctor_id  UUID NOT NULL REFERENCES doctors(id) ON DELETE CASCADE,
    clinic_id  UUID NOT NULL REFERENCES clinics(id) ON DELETE CASCADE,
    chair_id   UUID REFERENCES chairs(id),
    starts_at  TIMESTAMPTZ NOT NULL,
    ends_at    TIMESTAMPTZ NOT NULL CHECK (ends_at > starts_at)
);

CREATE TABLE doctor_leaves (
    id         UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    doctor_id  UUID NOT NULL REFERENCES doctors(id) ON DELETE CASCADE,
    starts_at  TIMESTAMPTZ NOT NULL,
    ends_at    TIMESTAMPTZ NOT NULL CHECK (ends_at > starts_at),
    reason     TEXT
);

-- ───────────────────────── Services ─────────────────────────
CREATE TABLE services (
    id                UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    organization_id   UUID NOT NULL REFERENCES organizations(id),
    code              TEXT NOT NULL,             -- "root-canal"
    name              TEXT NOT NULL,
    category          TEXT,
    description       TEXT,
    duration_minutes  SMALLINT NOT NULL CHECK (duration_minutes > 0),
    price_paise       BIGINT NOT NULL CHECK (price_paise >= 0),
    default_sittings  SMALLINT NOT NULL DEFAULT 1,
    is_active         BOOLEAN NOT NULL DEFAULT TRUE,
    sort_order        INT NOT NULL DEFAULT 0,
    UNIQUE (organization_id, code),
    UNIQUE (organization_id, id)
);

-- Which services each doctor performs, with optional price/duration overrides.
-- e.g. a junior does check-ups and cleanings; implants are booked only with the consultant,
-- whose fee for them can be higher.
CREATE TABLE doctor_services (
    doctor_id         UUID NOT NULL REFERENCES doctors(id) ON DELETE CASCADE,
    service_id        UUID NOT NULL REFERENCES services(id) ON DELETE CASCADE,
    price_paise       BIGINT CHECK (price_paise >= 0),
    duration_minutes  SMALLINT CHECK (duration_minutes > 0),
    PRIMARY KEY (doctor_id, service_id)
);

-- How a doctor is paid: a consultant's share of what was collected, a fixed fee per visit, or salaried.
-- service_id NULL = default rule for that doctor; a row with a service_id overrides it.
CREATE TABLE doctor_payout_rules (
    id                UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    doctor_id         UUID NOT NULL REFERENCES doctors(id) ON DELETE CASCADE,
    service_id        UUID REFERENCES services(id),
    basis             payout_basis NOT NULL,
    share_percent     NUMERIC(5,2) CHECK (share_percent BETWEEN 0 AND 100),
    fixed_paise       BIGINT CHECK (fixed_paise >= 0),
    valid_from        DATE NOT NULL DEFAULT current_date,
    valid_until       DATE,
    CHECK ((basis = 'percent_of_collection' AND share_percent IS NOT NULL)
        OR (basis = 'fixed_per_visit' AND fixed_paise IS NOT NULL)
        OR  basis = 'salaried')
);
CREATE UNIQUE INDEX doctor_payout_rules_active_idx
    ON doctor_payout_rules (doctor_id, COALESCE(service_id, '00000000-0000-0000-0000-000000000000'::uuid))
    WHERE valid_until IS NULL;

-- ───────────────────────── Patients ─────────────────────────
-- Login identity for the patient app (phone + OTP). Global: one person can book at several practices.
CREATE TABLE patient_accounts (
    id             UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    phone          TEXT NOT NULL UNIQUE,
    email          CITEXT,
    last_login_at  TIMESTAMPTZ,
    created_at     TIMESTAMPTZ NOT NULL DEFAULT now()
);

-- The clinical record, owned by one practice. One account can manage several patients (e.g. a parent and child).
CREATE TABLE patients (
    id               UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    organization_id  UUID NOT NULL REFERENCES organizations(id),
    account_id       UUID REFERENCES patient_accounts(id),
    patient_code     TEXT NOT NULL,              -- "P-0042", shown on files
    full_name        TEXT NOT NULL,
    phone            TEXT NOT NULL,
    email            CITEXT,
    date_of_birth    DATE,
    gender           gender_type NOT NULL DEFAULT 'undisclosed',
    address          TEXT,
    referred_by      TEXT,
    created_at       TIMESTAMPTZ NOT NULL DEFAULT now(),   -- "Patient since"
    deleted_at       TIMESTAMPTZ,                          -- soft delete / DPDP erasure workflow
    UNIQUE (organization_id, patient_code),
    UNIQUE (organization_id, id)
);
CREATE INDEX patients_phone_idx ON patients (organization_id, phone);
CREATE INDEX patients_name_idx  ON patients (organization_id, lower(full_name));

CREATE TABLE patient_alerts (
    id               UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    organization_id  UUID NOT NULL,
    patient_id       UUID NOT NULL,
    type             alert_type NOT NULL,
    description      TEXT NOT NULL,              -- "Allergic to penicillin"
    is_active        BOOLEAN NOT NULL DEFAULT TRUE,
    created_at       TIMESTAMPTZ NOT NULL DEFAULT now(),
    FOREIGN KEY (organization_id, patient_id) REFERENCES patients (organization_id, id) ON DELETE CASCADE
);

-- DPDP Act: record what each patient agreed to and when.
CREATE TABLE patient_consents (
    id               UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    organization_id  UUID NOT NULL,
    patient_id       UUID NOT NULL,
    purpose          TEXT NOT NULL,              -- "treatment", "reminders", "marketing"
    policy_version   TEXT NOT NULL,
    granted_at       TIMESTAMPTZ NOT NULL DEFAULT now(),
    withdrawn_at     TIMESTAMPTZ,
    FOREIGN KEY (organization_id, patient_id) REFERENCES patients (organization_id, id) ON DELETE CASCADE
);

-- ───────────────────────── Treatment and appointments ─────────────────────────
CREATE TABLE treatment_plans (
    id               UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    organization_id  UUID NOT NULL,
    patient_id       UUID NOT NULL,
    doctor_id        UUID NOT NULL,
    service_id       UUID NOT NULL,
    title            TEXT NOT NULL,              -- "Root canal, lower left molar"
    total_sittings   SMALLINT NOT NULL CHECK (total_sittings > 0),
    status           plan_status NOT NULL DEFAULT 'active',
    estimate_paise   BIGINT,
    started_on       DATE NOT NULL DEFAULT current_date,
    completed_on     DATE,
    UNIQUE (organization_id, id),
    FOREIGN KEY (organization_id, patient_id) REFERENCES patients (organization_id, id),
    FOREIGN KEY (organization_id, doctor_id)  REFERENCES doctors  (organization_id, id),
    FOREIGN KEY (organization_id, service_id) REFERENCES services (organization_id, id)
);

CREATE TABLE appointments (
    id                    UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    organization_id       UUID NOT NULL,
    booking_code          TEXT NOT NULL,         -- "BS-2481"
    clinic_id             UUID NOT NULL,
    doctor_id             UUID NOT NULL,         -- treating doctor (gets the credit/payout)
    assisting_doctor_id   UUID,                  -- e.g. junior assisting the consultant
    referred_by_doctor_id UUID,                  -- e.g. junior who referred the case to the consultant
    patient_id            UUID NOT NULL,
    service_id            UUID NOT NULL,
    chair_id              UUID REFERENCES chairs(id),
    treatment_plan_id     UUID,
    sitting_number        SMALLINT CHECK (sitting_number > 0),
    starts_at             TIMESTAMPTZ NOT NULL,
    ends_at               TIMESTAMPTZ NOT NULL CHECK (ends_at > starts_at),
    status                appointment_status NOT NULL DEFAULT 'scheduled',
    visit_type            visit_type NOT NULL,
    source                booking_source NOT NULL,
    concern               TEXT,                  -- what the patient typed when booking
    price_paise           BIGINT NOT NULL,       -- price agreed at booking time
    created_by_staff_id   UUID REFERENCES staff_users(id),
    created_by_account_id UUID REFERENCES patient_accounts(id),
    cancelled_at          TIMESTAMPTZ,
    cancel_reason         TEXT,
    rescheduled_from_id   UUID REFERENCES appointments(id),
    created_at            TIMESTAMPTZ NOT NULL DEFAULT now(),
    updated_at            TIMESTAMPTZ NOT NULL DEFAULT now(),
    UNIQUE (organization_id, booking_code),
    UNIQUE (organization_id, id),
    FOREIGN KEY (organization_id, clinic_id)         REFERENCES clinics  (organization_id, id),
    FOREIGN KEY (organization_id, doctor_id)         REFERENCES doctors  (organization_id, id),
    FOREIGN KEY (organization_id, assisting_doctor_id)   REFERENCES doctors (organization_id, id),
    FOREIGN KEY (organization_id, referred_by_doctor_id) REFERENCES doctors (organization_id, id),
    FOREIGN KEY (organization_id, patient_id)        REFERENCES patients (organization_id, id),
    FOREIGN KEY (organization_id, service_id)        REFERENCES services (organization_id, id),
    FOREIGN KEY (organization_id, treatment_plan_id) REFERENCES treatment_plans (organization_id, id),
    -- No double booking: a doctor (and a chair) can't have two live appointments that overlap.
    CONSTRAINT no_doctor_overlap EXCLUDE USING gist (
        doctor_id WITH =, tstzrange(starts_at, ends_at) WITH &&
    ) WHERE (status NOT IN ('cancelled', 'no_show')),
    CONSTRAINT no_chair_overlap EXCLUDE USING gist (
        chair_id WITH =, tstzrange(starts_at, ends_at) WITH &&
    ) WHERE (status NOT IN ('cancelled', 'no_show') AND chair_id IS NOT NULL)
);
CREATE INDEX appointments_day_idx     ON appointments (organization_id, doctor_id, starts_at);
CREATE INDEX appointments_chair_idx   ON appointments (organization_id, chair_id, starts_at);
CREATE INDEX appointments_patient_idx ON appointments (organization_id, patient_id, starts_at DESC);

-- Who moved an appointment to which status and when (check-in time, chair time, ...).
CREATE TABLE appointment_events (
    id              BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    appointment_id  UUID NOT NULL REFERENCES appointments(id) ON DELETE CASCADE,
    from_status     appointment_status,
    to_status       appointment_status NOT NULL,
    changed_by      UUID REFERENCES staff_users(id),
    changed_at      TIMESTAMPTZ NOT NULL DEFAULT now()
);

CREATE TABLE visit_notes (
    id              UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    appointment_id  UUID NOT NULL REFERENCES appointments(id) ON DELETE CASCADE,
    author_id       UUID NOT NULL REFERENCES staff_users(id),
    note            TEXT NOT NULL,
    teeth           TEXT[],                      -- FDI tooth numbers, e.g. {36,37}
    created_at      TIMESTAMPTZ NOT NULL DEFAULT now()
);

-- ───────────────────────── Billing ─────────────────────────
CREATE TABLE invoices (
    id               UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    organization_id  UUID NOT NULL,
    invoice_code     TEXT NOT NULL,              -- "INV-7076"
    clinic_id        UUID NOT NULL,
    patient_id       UUID NOT NULL,
    appointment_id   UUID,
    state            invoice_state NOT NULL DEFAULT 'issued',
    issued_at        TIMESTAMPTZ NOT NULL DEFAULT now(),
    discount_paise   BIGINT NOT NULL DEFAULT 0 CHECK (discount_paise >= 0),
    tax_paise        BIGINT NOT NULL DEFAULT 0 CHECK (tax_paise >= 0),
    notes            TEXT,
    UNIQUE (organization_id, invoice_code),
    UNIQUE (organization_id, id),
    FOREIGN KEY (organization_id, clinic_id)      REFERENCES clinics      (organization_id, id),
    FOREIGN KEY (organization_id, patient_id)     REFERENCES patients     (organization_id, id),
    FOREIGN KEY (organization_id, appointment_id) REFERENCES appointments (organization_id, id)
);

CREATE TABLE invoice_items (
    id                UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    invoice_id        UUID NOT NULL REFERENCES invoices(id) ON DELETE CASCADE,
    service_id        UUID REFERENCES services(id),
    description       TEXT NOT NULL,
    quantity          SMALLINT NOT NULL DEFAULT 1 CHECK (quantity > 0),
    unit_price_paise  BIGINT NOT NULL CHECK (unit_price_paise >= 0)
);

CREATE TABLE payments (
    id               UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    organization_id  UUID NOT NULL,
    invoice_id       UUID NOT NULL,
    kind             payment_kind NOT NULL DEFAULT 'payment',
    amount_paise     BIGINT NOT NULL CHECK (amount_paise > 0),
    method           payment_method NOT NULL,
    reference        TEXT,                       -- UPI txn id, card last 4, insurer claim no.
    received_at      TIMESTAMPTZ NOT NULL DEFAULT now(),
    received_by      UUID REFERENCES staff_users(id),
    FOREIGN KEY (organization_id, invoice_id) REFERENCES invoices (organization_id, id)
);
CREATE INDEX payments_day_idx ON payments (organization_id, received_at);

-- Money actually paid out to a doctor for a period (consultant settlements).
CREATE TABLE doctor_payouts (
    id               UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    organization_id  UUID NOT NULL,
    doctor_id        UUID NOT NULL,
    period_start     DATE NOT NULL,
    period_end       DATE NOT NULL CHECK (period_end >= period_start),
    amount_paise     BIGINT NOT NULL CHECK (amount_paise >= 0),
    method           payment_method NOT NULL,
    reference        TEXT,
    paid_at          TIMESTAMPTZ NOT NULL DEFAULT now(),
    paid_by          UUID REFERENCES staff_users(id),
    FOREIGN KEY (organization_id, doctor_id) REFERENCES doctors (organization_id, id)
);

-- ───────────────────────── Support tables ─────────────────────────
-- Per-tenant counters for readable codes (BS-####, INV-####, P-####).
CREATE TABLE code_counters (
    organization_id  UUID NOT NULL REFERENCES organizations(id),
    kind             TEXT NOT NULL,              -- 'booking' | 'invoice' | 'patient'
    next_value       BIGINT NOT NULL DEFAULT 1,
    PRIMARY KEY (organization_id, kind)
);

CREATE TABLE audit_log (
    id               BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    organization_id  UUID,
    actor_staff_id   UUID,
    actor_account_id UUID,
    action           TEXT NOT NULL,              -- 'patient.view', 'payment.create', ...
    entity_type      TEXT NOT NULL,
    entity_id        UUID,
    details          JSONB,
    at               TIMESTAMPTZ NOT NULL DEFAULT now()
);
CREATE INDEX audit_log_org_idx ON audit_log (organization_id, at DESC);

-- ───────────────────────── Derived data (views) ─────────────────────────
-- Paid / Partially paid / Due is calculated, never stored, so it can't go stale.
CREATE VIEW invoice_balances WITH (security_invoker = true) AS
SELECT i.id AS invoice_id, i.organization_id, i.patient_id, i.invoice_code, i.issued_at,
       t.total_paise,
       COALESCE(p.paid_paise, 0)                AS paid_paise,
       t.total_paise - COALESCE(p.paid_paise, 0) AS due_paise,
       CASE WHEN COALESCE(p.paid_paise, 0) >= t.total_paise THEN 'paid'
            WHEN COALESCE(p.paid_paise, 0) > 0              THEN 'partially_paid'
            ELSE 'due' END                       AS payment_status
FROM invoices i
CROSS JOIN LATERAL (
    SELECT COALESCE(SUM(quantity * unit_price_paise), 0) - i.discount_paise + i.tax_paise AS total_paise
    FROM invoice_items WHERE invoice_id = i.id
) t
LEFT JOIN LATERAL (
    SELECT SUM(CASE kind WHEN 'payment' THEN amount_paise ELSE -amount_paise END) AS paid_paise
    FROM payments WHERE invoice_id = i.id
) p ON TRUE
WHERE i.state = 'issued';

-- What the Patients list needs. "New" = no completed visit yet.
CREATE VIEW patient_summaries WITH (security_invoker = true) AS
SELECT pt.id AS patient_id, pt.organization_id, pt.full_name, pt.phone, pt.created_at AS patient_since,
       COUNT(a.*) FILTER (WHERE a.status = 'completed')                         AS completed_visits,
       MAX(a.starts_at) FILTER (WHERE a.status = 'completed')                   AS last_visit_at,
       MIN(a.starts_at) FILTER (WHERE a.status = 'scheduled' AND a.starts_at > now()) AS next_visit_at,
       COUNT(a.*) FILTER (WHERE a.status = 'completed') = 0                     AS is_new,
       COALESCE((SELECT SUM(due_paise) FROM invoice_balances b WHERE b.patient_id = pt.id), 0) AS due_paise
FROM patients pt
LEFT JOIN appointments a ON a.patient_id = pt.id
WHERE pt.deleted_at IS NULL
GROUP BY pt.id;

-- Each doctor's earnings per completed visit, from what was actually collected.
-- The owner sees everyone's; a consultant sees only their own (filter by doctor_id in the API).
CREATE VIEW doctor_earnings WITH (security_invoker = true) AS
SELECT a.organization_id, a.doctor_id, a.id AS appointment_id, a.starts_at, a.service_id,
       COALESCE(b.paid_paise, 0) AS collected_paise,
       r.basis,
       CASE r.basis
         WHEN 'percent_of_collection' THEN ROUND(COALESCE(b.paid_paise, 0) * r.share_percent / 100)::bigint
         WHEN 'fixed_per_visit'       THEN r.fixed_paise
         ELSE 0 END AS doctor_share_paise
FROM appointments a
LEFT JOIN invoices i         ON i.appointment_id = a.id AND i.state = 'issued'
LEFT JOIN invoice_balances b ON b.invoice_id = i.id
LEFT JOIN LATERAL (
    SELECT * FROM doctor_payout_rules pr
    WHERE pr.doctor_id = a.doctor_id
      AND (pr.service_id = a.service_id OR pr.service_id IS NULL)
      AND pr.valid_from <= a.starts_at::date
      AND (pr.valid_until IS NULL OR pr.valid_until >= a.starts_at::date)
    ORDER BY pr.service_id IS NULL, pr.valid_from DESC   -- service-specific rule wins
    LIMIT 1
) r ON TRUE
WHERE a.status = 'completed';

-- ───────────────────────── Row-level security ─────────────────────────
-- The API sets the tenant per transaction:  SELECT set_config('app.org_id', '<uuid>', true);
-- NULLIF: after a transaction ends, PostgreSQL leaves the setting as '' (not NULL), which must match nothing.
-- The app connects as a role that is NOT the table owner, so these policies always apply.
DO $$
DECLARE t TEXT;
BEGIN
  FOREACH t IN ARRAY ARRAY['clinics','doctors','services','patients','patient_alerts','patient_consents',
                           'treatment_plans','appointments','invoices','payments','code_counters','memberships',
                           'doctor_payouts']
  LOOP
    EXECUTE format('ALTER TABLE %I ENABLE ROW LEVEL SECURITY', t);
    EXECUTE format($p$CREATE POLICY tenant_isolation ON %I
                     USING (organization_id = NULLIF(current_setting('app.org_id', true), '')::uuid)
                     WITH CHECK (organization_id = NULLIF(current_setting('app.org_id', true), '')::uuid)$p$, t);
  END LOOP;
END $$;
