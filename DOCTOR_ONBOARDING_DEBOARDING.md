# Doctor & Clinic Onboarding and Deboarding Guide

This guide covers the exact APIs, headers, sample JSON payloads, step-by-step commands, Flutter app considerations (`DoctorsApp` and `clinicbook`), and operational gotchas for onboarding and deboarding doctors in `brightsmile-backend`.

---

## 1. Base URLs & Required Headers

### Base URLs

| Environment | Branch | Cloud Run Service | How to get the Base URL |
|---|---|---|---|
| **PROD** | `main` | `brightsmile-backend` | `gcloud run services describe brightsmile-backend --region=asia-south1 --project=eastern-haven-413610 --format='value(status.url)'` |
| **DEV** | `develop` | `brightsmile-backend-dev` | `gcloud run services describe brightsmile-backend-dev --region=asia-south1 --project=eastern-haven-413610 --format='value(status.url)'` |
| **Local** | any | Local Spring Boot | `http://localhost:8080` |

### Required Headers (for all `/api/admin/**` calls)

| Header | Required | Value |
|---|---|---|
| `X-Admin-Key` | **Yes** | Your `ADMIN_API_KEY` (PROD), `DEV_ADMIN_API_KEY` (DEV), or `app.admin.api-key` (Local) |
| `Content-Type` | **Yes** (on `POST` with JSON body) | `application/json` |

> **Security tip:** Read your admin key into a shell variable without saving it in Bash history:
> ```bash
> export BASE_URL="https://<your-cloud-run-service-url>"
> IFS= read -r -s -p "Enter X-Admin-Key: " ADMIN_KEY && echo
> ```
> Run `unset ADMIN_KEY` when finished.

---

## 2. Admin API Endpoint Summary

| Action | Method & Path | Query Params | Success Status |
|---|---|---|---|
| Onboard a new clinic (+ optional owner doctor) | `POST /api/admin/clinics` | none | `201 Created` |
| Onboard a new doctor into an existing clinic | `POST /api/admin/doctors` | none | `201 Created` |
| Deactivate (soft-deboard) a doctor | `POST /api/admin/doctors/{doctorId}/deactivate` | `organizationId=<UUID>` | `200 OK` |
| Hard-delete a doctor (no clinical history only) | `DELETE /api/admin/doctors/{doctorId}` | `organizationId=<UUID>` | `204 No Content` |

---

## 3. Prerequisite: Finding Required UUIDs (`organizationId`, `clinicId`, `chairId`, `serviceId`, `doctorId`)

When onboarding a doctor into an **existing** clinic (or deboarding an existing doctor), you need these UUIDs:

1. **From Public Clinic APIs (no auth required):**
   - **Clinic location (`clinicId`)**: `GET ${BASE_URL}/api/clinics/{slug}` -> `locations[].id`
   - **Services (`serviceId`)**: `GET ${BASE_URL}/api/clinics/{slug}/services` -> `[].id`
   - **Doctors (`doctorId`)**: `GET ${BASE_URL}/api/clinics/{slug}/doctors` -> `[].id`
   - **Chairs (`chairId`)**: `GET ${BASE_URL}/api/clinics/{slug}/slots?serviceId=<UUID>&date=YYYY-MM-DD` -> `groups[].slots[].chairId`
2. **From `POST /api/admin/clinics` response:**
   - If you created the clinic via the admin API, save `organizationId`, `clinicId`, `chairs[].id`, `services[].id`, and `doctor.doctorId` from the `201` response.
3. **From PostgreSQL directly** (useful for `organizationId` and `chairId` on pre-existing seeded clinics):
   ```sql
   SELECT id, slug, name FROM organizations;
   SELECT id, organization_id, name FROM clinics;
   SELECT id, clinic_id, name FROM chairs;
   SELECT id, organization_id, display_name, is_active FROM doctors;
   ```

---

## 4. Onboarding a New Doctor (Into an Existing Clinic)

### Endpoint
`POST /api/admin/doctors`

### Field Reference

| Field | Type | Required | Notes / Allowed Values |
|---|---|---|---|
| `organizationId` | UUID | **Yes** | Target clinic organization UUID |
| `displayName` | String | **Yes** | Shown to patients and staff (e.g. `"Dr. Priya Nair"`) |
| `doctorType` | String | No (default: `"associate"`) | `"owner"`, `"associate"`, `"junior"`, `"consultant"` |
| `supervisorDoctorId` | UUID | No | Another doctor's UUID in the same org (e.g. for `"junior"`) |
| `phone` | String | No* | **Required if the doctor should log into DoctorsApp.** Normalized automatically (e.g. `"+919876543210"`). Creates/updates `staff_users` + `memberships`. |
| `email` | String | No | Optional staff email (must be unique across `staff_users`) |
| `staffRole` | String | No | Defaults to `"owner"` if `doctorType == "owner"`, else `"doctor"`. Allowed: `"owner"`, `"doctor"`, `"receptionist"`, `"assistant"` |
| `calendarColor` | String | No | Hex color for schedule UI (e.g. `"#2563EB"`) |
| `qualifications` | String | No | e.g. `"BDS, MDS (Endodontics)"` |
| `specialty` | String | No | e.g. `"Root Canal Specialist"` |
| `registrationNumber` | String | No | Dental council registration number |
| `experienceYears` | Integer | No | Must be `>= 0` |
| `bio` | String | No | Short doctor bio |
| `photoUrl` | String | No | Public HTTPS URL for doctor's photo |
| `availability` | Array | No | Weekly bookable schedule slots. **If omitted, the doctor will have no bookable slots.** Each item: `clinicId` (required), `chairId` (optional, must belong to `clinicId`), `weekday` (`1`=Mon .. `7`=Sun), `startsAt` (`"HH:mm"`), `endsAt` (`"HH:mm"`), `slotMinutes` (default `30`), `validFrom` (`"YYYY-MM-DD"`, default today in clinic timezone). |
| `services` | Array | No | Services this doctor performs. Each item: `serviceId` (required), `pricePaise` (optional override in paise, e.g. `60000` = ₹600), `durationMinutes` (optional override). |

### Sample Request (`curl`)

```bash
curl -X POST "${BASE_URL}/api/admin/doctors" \
  -H "Content-Type: application/json" \
  -H "X-Admin-Key: ${ADMIN_KEY}" \
  -d '{
    "organizationId": "11111111-1111-1111-1111-111111111111",
    "displayName": "Dr. Priya Nair",
    "doctorType": "associate",
    "phone": "+919876543210",
    "email": "priya.nair@example.com",
    "staffRole": "doctor",
    "calendarColor": "#2563EB",
    "qualifications": "BDS, MDS (Endodontics)",
    "specialty": "Endodontist",
    "registrationNumber": "MH-45821",
    "experienceYears": 6,
    "bio": "Specializes in painless root canal and restorative dentistry.",
    "availability": [
      {
        "clinicId": "22222222-2222-2222-2222-222222222222",
        "chairId": "33333333-3333-3333-3333-333333333333",
        "weekday": 1,
        "startsAt": "10:00",
        "endsAt": "14:00",
        "slotMinutes": 30
      },
      {
        "clinicId": "22222222-2222-2222-2222-222222222222",
        "chairId": "33333333-3333-3333-3333-333333333333",
        "weekday": 3,
        "startsAt": "10:00",
        "endsAt": "14:00",
        "slotMinutes": 30
      }
    ],
    "services": [
      {
        "serviceId": "44444444-4444-4444-4444-444444444444",
        "pricePaise": 50000,
        "durationMinutes": 30
      }
    ]
  }'
```

### Sample Response (`201 Created`)

```json
{
  "doctorId": "9a7c2e10-4b21-4c8d-8e1a-123456789abc",
  "organizationId": "11111111-1111-1111-1111-111111111111",
  "staffUserId": "7f3b9d01-9a11-4f2c-b123-abcdef012345",
  "displayName": "Dr. Priya Nair",
  "doctorType": "associate",
  "staffRole": "doctor",
  "isActive": true,
  "availabilityIds": [
    "aaaa1111-...",
    "bbbb2222-..."
  ]
}
```

### Post-Onboarding Verification
1. Check `GET ${BASE_URL}/api/clinics/{slug}/doctors` — the new doctor should appear immediately.
2. Check `GET ${BASE_URL}/api/clinics/{slug}/slots?serviceId=<UUID>&date=<next-available-date>&doctorId=<doctorId>` — slots should be returned.
3. Have the doctor sign into **DoctorsApp** with their phone number + OTP.

---

## 5. Onboarding a Brand-New Clinic (Optional Reference)

If you are onboarding a completely new clinic + its owner doctor in one transaction:

### Endpoint
`POST /api/admin/clinics`

### Sample Request (`curl`)

```bash
curl -X POST "${BASE_URL}/api/admin/clinics" \
  -H "Content-Type: application/json" \
  -H "X-Admin-Key: ${ADMIN_KEY}" \
  -d '{
    "slug": "smile-studio",
    "name": "Smile Studio Dental",
    "appName": "Smile Studio",
    "bookingPrefix": "SS",
    "patientPrefix": "P",
    "primaryColor": "#0D9488",
    "timezone": "Asia/Kolkata",
    "currency": "INR",
    "clinic": {
      "name": "Smile Studio - Indiranagar",
      "addressLine": "100 Feet Road, Indiranagar",
      "city": "Bengaluru",
      "pincode": "560038",
      "phone": "+918012345678",
      "hours": [
        { "weekday": 1, "opensAt": "09:00", "closesAt": "20:00" },
        { "weekday": 2, "opensAt": "09:00", "closesAt": "20:00" },
        { "weekday": 3, "opensAt": "09:00", "closesAt": "20:00" },
        { "weekday": 4, "opensAt": "09:00", "closesAt": "20:00" },
        { "weekday": 5, "opensAt": "09:00", "closesAt": "20:00" },
        { "weekday": 6, "opensAt": "09:00", "closesAt": "14:00" }
      ],
      "chairs": ["Chair 1", "Chair 2"]
    },
    "services": [
      {
        "code": "consult",
        "name": "Dental Consultation",
        "category": "General",
        "durationMinutes": 30,
        "pricePaise": 50000
      }
    ],
    "ownerDoctor": {
      "displayName": "Dr. Meera Iyer",
      "phone": "+919900112233",
      "email": "meera@smilestudio.in",
      "qualifications": "BDS, MDS",
      "specialty": "General Dentistry",
      "experienceYears": 10,
      "availability": [
        { "weekday": 1, "startsAt": "09:30", "endsAt": "13:30", "slotMinutes": 30 }
      ]
    }
  }'
```

---

## 6. Deboarding a Doctor: Deactivate vs. Hard-Delete

Choose the right endpoint:

| Scenario | Use | Why |
|---|---|---|
| Doctor is leaving / on long leave / has **any** past or upcoming appointments, treatment plans, payouts, or supervised junior doctors | **`POST /api/admin/doctors/{doctorId}/deactivate`** (Recommended default) | Preserves clinical/audit history, hides doctor from public booking, ends future availability, and revokes DoctorsApp login. Safe & idempotent. |
| Doctor was added by mistake and has **zero** appointments, treatment plans, payouts, and supervises no other doctors | **`DELETE /api/admin/doctors/{doctorId}`** | Permanently removes the doctor row (cascades availability, leaves, extra sessions, doctor_services, payout rules) and deletes their membership. Returns `409 Conflict` if any history exists. |

---

### Option A: Deactivate a Doctor (Soft Deboard — Recommended)

**What happens in one atomic transaction:**
1. Sets `doctors.is_active = false` (removes doctor from `GET /api/clinics/{slug}/doctors` and slot generation).
2. Sets `valid_until = CURRENT_DATE` on all open `doctor_availability` rows (`valid_until IS NULL OR valid_until > CURRENT_DATE`).
3. Deletes the doctor's `memberships` row for that organization (revoking DoctorsApp OTP login), unless the same `staff_user_id` has another active doctor profile in that org.

#### Endpoint
`POST /api/admin/doctors/{doctorId}/deactivate?organizationId={organizationId}`

#### Sample Request (`curl`) — no request body needed

```bash
curl -X POST "${BASE_URL}/api/admin/doctors/9a7c2e10-4b21-4c8d-8e1a-123456789abc/deactivate?organizationId=11111111-1111-1111-1111-111111111111" \
  -H "X-Admin-Key: ${ADMIN_KEY}"
```

#### Sample Response (`200 OK`)

```json
{
  "doctorId": "9a7c2e10-4b21-4c8d-8e1a-123456789abc",
  "organizationId": "11111111-1111-1111-1111-111111111111",
  "isActive": false,
  "availabilityClosed": 2,
  "membershipRevoked": true
}
```
*(Calling it again returns `200 OK` with `availabilityClosed: 0` and `membershipRevoked: false`.)*

---

### Option B: Hard-Delete a Doctor (Mistake / Fresh Profile Only)

#### Endpoint
`DELETE /api/admin/doctors/{doctorId}?organizationId={organizationId}`

#### Sample Request (`curl`) — no request body needed

```bash
curl -i -X DELETE "${BASE_URL}/api/admin/doctors/9a7c2e10-4b21-4c8d-8e1a-123456789abc?organizationId=11111111-1111-1111-1111-111111111111" \
  -H "X-Admin-Key: ${ADMIN_KEY}"
```

#### Responses
- **`204 No Content`**: Doctor, cascaded schedules/services/leaves/payout-rules, and membership deleted.
- **`409 Conflict`**: Doctor has appointments, treatment plans, payout records, or supervised doctors. Response message instructs you to call `POST /api/admin/doctors/{doctorId}/deactivate` instead.
- **`404 Not Found`**: `doctorId` does not exist in `organizationId`.

---

## 7. What Needs to Be Done on the Flutter Side?

### `DoctorsApp` (Staff / Doctor App — `abhishekyavi/DoctorsApp`)
- **Adding a doctor to an existing clinic:** **No Flutter code change or app rebuild needed.** Once `POST /api/admin/doctors` succeeds with the doctor's `phone`, they can open `DoctorsApp` (built with `--dart-define=CLINIC_SLUG=<slug>`) and log in immediately via phone + OTP.
- **Deboarding a doctor from an existing clinic:** **No Flutter code change needed.** Their membership is deleted so OTP login is blocked immediately. *(See Gotcha #1 below about already-issued JWTs.)*
- **Onboarding a brand-new clinic:** Build/deploy `DoctorsApp` with:
  ```bash
  flutter build ... \
    --dart-define=API_BASE_URL=https://<your-cloud-run-url> \
    --dart-define=CLINIC_SLUG=<new-clinic-slug>
  ```

### `clinicbook` (Patient App — `abhishekyavi/clinicbook`)
- **Adding/removing an associate doctor in an existing clinic:**
  - **Booking slots update automatically** from `GET /api/clinics/{slug}/slots` (no Flutter release required).
  - **However**, `clinicbook` currently displays the clinic's primary dentist profile (name, photo, qualifications, bio, rating) statically from `lib/config/brandings.dart` (`DentistBrandings.<clinic>.dentist`). If you replace the **primary/owner dentist** shown on the clinic home screen, update `lib/config/brandings.dart` and ship a new `clinicbook` build.
- **Onboarding a brand-new clinic:**
  1. Add a new `DentistBranding` entry in `clinicbook/lib/config/brandings.dart` with `tenantId` matching the backend `organizations.slug`.
  2. Add a new entrypoint `lib/main_<clinic>.dart` (like `main_drsunil.dart` / `main_drsharma.dart`).
  3. Ensure the service `code`s created in the backend match the service codes configured in `clinicbook` (so `ApiClinicBackend` maps them to backend UUIDs).

---

## 8. Important Operational Gotchas (Things Easy to Miss)

1. **Existing DoctorsApp JWTs stay valid until expiry (7 days):**
   - `app.jwt.ttl-minutes` is `10080` (7 days), and JWT validation is stateless. Deactivating/deleting a doctor blocks all **new** OTP logins immediately, but if the doctor is already logged in on their phone, their existing token remains valid until expiry (or until `JWT_SECRET` is rotated, which logs out *all* users). For hostile/urgent offboarding, ask the doctor to sign out or rotate `JWT_SECRET`.
2. **Upcoming appointments are NOT auto-cancelled on deactivate:**
   - Deactivating a doctor stops **new** bookings, but already-scheduled future appointments remain `scheduled`. Before or right after deactivating a doctor, check `GET /api/clinics/{slug}/staff/appointments` and reassign or cancel their upcoming appointments so patients aren't left hanging.
3. **Chair overlap validation (`409 Conflict`):**
   - PostgreSQL enforces exclusion constraints on `doctor_availability`. Two doctors cannot be assigned to the **same `chairId`** on overlapping `weekday` + `startsAt..endsAt` windows. Either assign a different `chairId`, use non-overlapping hours, or leave `chairId` null.
4. **Duplicate active phone (`409 Conflict`):**
   - You cannot onboard two **active** doctors with the same `phone` in the same organization. If a doctor left and is rejoining, make sure their old profile was deactivated first — then `POST /api/admin/doctors` will cleanly reactivate their `staff_users` record and restore their `memberships` row.
5. **No `availability` = no slots:**
   - `availability` is optional on `POST /api/admin/doctors`. If you omit it, the doctor is created and can log into `DoctorsApp`, but patients will not see any bookable slots for them until availability rows are added.
6. **Admin API returns `401` if `ADMIN_API_KEY` is blank/missing:**
   - Both PROD (`ADMIN_API_KEY`) and DEV (`DEV_ADMIN_API_KEY`) must be mounted in Cloud Run Secret Manager (see `SECRETS_AND_ENV_VARS.md`).
7. **Swagger UI for interactive testing:**
   - You can also test all `/api/admin/**` endpoints from `${BASE_URL}/swagger-ui.html` by clicking **Authorize** and pasting your `X-Admin-Key` under `adminKey` (if Swagger is enabled in that environment).
