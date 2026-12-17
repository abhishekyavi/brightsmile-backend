# BrightSmile backend

One Spring Boot API for the BrightSmile **patient app** and (later) the **doctor app**, on PostgreSQL
(DigitalOcean Managed PostgreSQL 18). All demo data is fictional.

**Step 1 (this version):** patient OTP login, clinic info, services, doctors, free slots, and appointment
booking (book, list, detail, cancel, reschedule). Test it in Postman first.

| | |
|---|---|
| Stack | Java 21, Spring Boot 4.2, Gradle (wrapper included), Spring JDBC, Flyway, Spring Security + JWT, springdoc |
| Database | 28 tables, 3 views, row-level security per clinic (`src/main/resources/db/migration`) |
| Tests | JUnit 5 + Testcontainers PostgreSQL 18 (needs Docker) |

## 1. Prerequisites
- Java 21 (`java -version`)
- Docker, only for running the tests
- A PostgreSQL 18 database (DigitalOcean or local)

## 2. Prepare the DigitalOcean database (once)

1. In DigitalOcean, open the cluster, go to **Settings → Trusted sources** and add your computer's IP.
2. Optional but recommended: create a database named `brightsmile` (**Users & Databases → Add database**)
   instead of using `defaultdb`.
3. Connect as `doadmin` (DBeaver, pgAdmin or `psql`) to that database and create the login the API will use:
   ```sql
   CREATE ROLE app_api WITH LOGIN PASSWORD 'choose-a-strong-password';
   ```
   Why two logins: `doadmin` owns the tables and is used only by Flyway for migrations. The API connects as
   `app_api`, which does **not** own the tables, so PostgreSQL's row-level security always applies and one
   clinic can never read another clinic's rows. The first migration grants `app_api` the table permissions.

## 3. Fill in your credentials

```bash
cp src/main/resources/application-local.yml.example src/main/resources/application-local.yml
```

Edit `application-local.yml` (it is gitignored, so it is never committed):

| Placeholder | Value (DigitalOcean: **Connection details → Public network**) |
|---|---|
| `<DB_HOST>` | e.g. `db-postgresql-blr1-xxxxx-do-user-xxxx.k.db.ondigitalocean.com` |
| `<DB_PORT>` | usually `25060` |
| `<DB_NAME>` | `brightsmile` (or `defaultdb`) |
| `<APP_DB_USER>` / `<APP_DB_PASSWORD>` | `app_api` and the password from step 2 |
| `<MIGRATION_DB_USER>` / `<MIGRATION_DB_PASSWORD>` | `doadmin` and its password |
| `<LONG_RANDOM_SECRET_AT_LEAST_32_CHARS>` | any long random string, e.g. output of `openssl rand -base64 48` |

Keep `?sslmode=require` in the URL; DigitalOcean only accepts SSL connections.

## 4. Run

```bash
./gradlew bootRun
```

The `local` profile is the default. On first start Flyway creates the 28 tables and 3 views, grants `app_api`
access and loads three fictional demo clinics (`db/demo`). Restarting is safe: migrations run once and
the demo seed never duplicates rows.

| Slug | Clinic | Dentist | Booking codes | Seeded staff phone (OTP `123456`) |
|---|---|---|---|---|
| `brightsmile` | BrightSmile Dental Care, Pune | Dr. Ananya Kulkarni | `BS-####` | `+919900000001` |
| `dr-sharma` | Sharma Dental Care, Bengaluru | Dr. Rohit Sharma | `SD-####` | `+919900000002` |
| `dr-patel` | Patel Smile Studio, Ahmedabad | Dr. Meera Patel | `PS-####` | `+919900000003` |
| `faciomax` | FacioMax Dental Clinic, Bengaluru | Dr. Sunil Dutt | `FM-####` | `+919900000004` |

The slugs match the `tenantId` of each flavor of the `clinicbook` patient app, so each flavor talks to its own clinic.

- API: http://localhost:8080
- Swagger UI: http://localhost:8080/swagger-ui.html (click **Authorize** and paste the token for `/me` calls)
- CORS: browsers on `http://localhost:<any port>` and `http://127.0.0.1:<any port>` may call `/api/**`, so the
  Flutter web app (`flutter run -d chrome`) works out of the box. Change `app.cors.allowed-origin-patterns` to allow
  other origins.

## 5. Test in Postman

1. **Import** both files from `postman/`: `BrightSmile-Patient.postman_collection.json` and
   `local.postman_environment.json`.
2. Select the **BrightSmile local** environment (top right).
3. Run the requests in order, or click **Run collection**:

| # | Request | What it does |
|---|---|---|
| 1 | Request OTP | Dev mode: no SMS is sent |
| 2 | Verify OTP | OTP `123456`; saves the token for the rest |
| 3–5 | Clinic info, Services, Doctors | Public reads; saves the first service |
| 6 | Slots | Next open day (skips Sunday); saves the first free time |
| 7 | Register patient | Creates a patient file (`P-0001`) |
| 8 | Book appointment | `201`, booking code `BS-1001` |
| 9 | Book the same slot again | `409 Slot no longer available` |
| 10–11 | Upcoming bookings, detail | |
| 12 | Reschedule | Moves the booking to the last free slot of the day |
| 13 | Cancel | The slot becomes free again |
| 14 | Past bookings | Shows the cancelled ones |

The environment's `phone` is `9876543210`; change it to sign in as a different patient.

## API (Step 1)

All clinic URLs contain the clinic's slug (`brightsmile`). Unknown slug → `404`.

| Method | Path | Auth |
|---|---|---|
| POST | `/api/auth/otp/request` `{phone}` | public |
| POST | `/api/auth/otp/verify` `{phone, otp}` → `{token, accountId, isNewAccount}` | public |
| GET | `/api/clinics/{slug}` | public |
| GET | `/api/clinics/{slug}/services` | public |
| GET | `/api/clinics/{slug}/doctors?serviceId=` | public |
| GET | `/api/clinics/{slug}/slots?serviceId=&date=YYYY-MM-DD&doctorId=` | public |
| GET / POST | `/api/clinics/{slug}/me/patients` | patient token |
| POST | `/api/clinics/{slug}/me/appointments` | patient token |
| GET | `/api/clinics/{slug}/me/appointments?scope=upcoming\|past` | patient token |
| GET | `/api/clinics/{slug}/me/appointments/{id}` | patient token |
| POST | `/api/clinics/{slug}/me/appointments/{id}/cancel` `{reason?}` | patient token |
| POST | `/api/clinics/{slug}/me/appointments/{id}/reschedule` `{startsAt, doctorId?}` | patient token |

## Staff / Doctor API (Step 2)

| Method | Path | Auth |
|---|---|---|
| POST | `/api/clinics/{slug}/staff/auth/otp/request` `{phone}` | public |
| POST | `/api/clinics/{slug}/staff/auth/otp/verify` `{phone, otp}` → `{token, expiresAt, staffUserId, fullName, role, doctorId, clinic}` | public |
| GET | `/api/clinics/{slug}/staff/me` | staff token (`org` must match `{slug}`) |
| GET | `/api/clinics/{slug}/staff/appointments?from=YYYY-MM-DD&to=YYYY-MM-DD[&doctorId=]` | staff token (max 62 days; `doctor` sees own only) |
| GET | `/api/clinics/{slug}/staff/appointments/{id}` | staff token (includes patient's last 3 visits) |
| POST | `/api/clinics/{slug}/staff/appointments/{id}/status` `{status, reason?}` | staff token (`scheduled→checked_in→in_chair→completed`, `no_show`, `cancelled`) |

- Errors are RFC 7807 JSON (`application/problem+json`) with `status`, `title` and `detail`; validation
  errors add an `errors` map per field.
- Money comes as `pricePaise` (integer) and `priceRupees` (`"500.00"`).
- Times are ISO-8601 with the clinic's offset, e.g. `2026-12-16T10:00:00+05:30`.

## How it works

- **Clinic separation:** the slug is resolved to the clinic's `organization_id`, and every transaction starts
  with `SELECT set_config('app.org_id', <id>, true)` (`TenantAwareTransactionManager`). Row-level security
  then hides every other clinic's rows. The setting is transaction-local, so it is safe with connection pools.
- **No double booking:** slots are worked out from `doctor_availability`, minus live appointments, leaves,
  closures and past times. If two people book the same slot at the same moment, PostgreSQL's exclusion
  constraint lets only one through and the other gets `409`.
- **Reschedule** cancels the old booking and creates the new one in one transaction; if the new time is
  taken, nothing changes.
- **OTP:** development mode accepts `app.otp.fixed-code` and sends no SMS. Leave it empty to disable login
  until a real SMS provider is added.

## Tests

```bash
./gradlew build      # compiles and runs the Testcontainers tests (Docker must be running)
```

GitHub Actions runs the same on every pull request.

## Next steps
- Step 2: doctor app API (staff login, today's schedule, check-in/complete, patients).
- Step 3: invoices and payments.
- Real SMS OTP (e.g. MSG91), then connecting the Flutter apps and deployment.
