# Adding New Secrets and Environment Variables (PROD & DEV)

This guide explains the exact steps to add a new **secret** (API key, password, token) or **non-secret environment variable** (feature flag, URL, config value) to `brightsmile-backend` across both **PROD (`main`)** and **DEV (`develop`)**.

---

## Quick Reference: PROD vs DEV

| Setting | PROD (`main`) | DEV (`develop`) |
|---|---|---|
| **Git branch** | `main` | `develop` |
| **GCP Project** | `eastern-haven-413610` | `eastern-haven-413610` |
| **Region** | `asia-south1` | `asia-south1` |
| **Cloud Run Service** | `brightsmile-backend` | `brightsmile-backend-dev` |
| **Runtime Service Account** | `clinicbook-run-sa@eastern-haven-413610.iam.gserviceaccount.com` | `brightsmile-dev-run-sa@eastern-haven-413610.iam.gserviceaccount.com` |
| **Spring Profile** | `prod` (`src/main/resources/application-prod.yml`) | `dev` (`src/main/resources/application-dev.yml`) |
| **Deploy Workflow** | `.github/workflows/deploy.yml` | `.github/workflows/deploy-dev.yml` |
| **Secret Name Convention** | `MY_SECRET` (no prefix) | `DEV_MY_SECRET` (`DEV_` prefix) |
| **How Cloud Run config is updated** | Workflow updates **only the image** — env vars & secrets are configured once on Cloud Run and preserved across deploys. | Workflow passes **`env_vars:` and `secrets:` explicitly** on every deploy — must be declared in `deploy-dev.yml`. |

> **Golden Rule (Order of Operations):**
> Always **create the secret in Google Cloud Secret Manager and grant IAM access FIRST**, *before* merging the PR that references it.
> - On **DEV**, `deploy-dev.yml` passes `--update-secrets`, so if `DEV_<NAME>` does not exist in Secret Manager yet, `gcloud run deploy` fails immediately.
> - On **PROD**, if `application-prod.yml` uses `${MY_VAR}` without a default (`${MY_VAR:}`), the container will fail to start unless `MY_VAR` is already mounted on Cloud Run.

---

## Part 1: Adding a New SECRET (API Key, Password, Token)

Suppose you want to add a new Spring property `app.my-feature.api-key` read from env var `MY_API_KEY`.

### Step 1 — Add the property in code (never commit real values)

1. **`src/main/resources/application.yml`** — add a safe empty default so tests and local runs don't crash if unset:
   ```yaml
   app:
     my-feature:
       api-key: ""
   ```
2. **`src/main/resources/application-local.yml.example`** — add a placeholder for local development:
   ```yaml
   app:
     my-feature:
       api-key: <MY_API_KEY>
   ```
3. **`src/main/resources/application-prod.yml`** (on `main`) — reference the env var:
   ```yaml
   app:
     my-feature:
       api-key: ${MY_API_KEY:}   # omit the trailing ':' if the app MUST fail to start when unset
   ```
4. **`src/main/resources/application-dev.yml`** (on `develop`) — same reference:
   ```yaml
   app:
     my-feature:
       api-key: ${MY_API_KEY:}
   ```
5. **`src/test/resources/application-test.yml`** — add a dummy test-only value if integration tests need it.

---

### Step 2 — PROD (`main`): Create Secret & Mount on `brightsmile-backend`

Do this **before** merging your PR into `main`.

#### Option A — Google Cloud Shell (recommended, copy-paste)

```bash
export PROJECT_ID="eastern-haven-413610"
export SECRET_NAME="MY_API_KEY"

# Read the secret interactively without echoing or saving it in shell history
# (for a newly generated random key instead, pipe: openssl rand -hex 32 | tr -d '\n' | gcloud secrets create ...)
IFS= read -r -s -p "Enter PROD secret value: " SECRET_VALUE && echo

# 1. Create the secret in Secret Manager (no trailing newline)
printf '%s' "${SECRET_VALUE}" | gcloud secrets create "${SECRET_NAME}" \
  --data-file=- \
  --replication-policy="automatic" \
  --project="${PROJECT_ID}"
unset SECRET_VALUE

# 2. Grant the PROD Cloud Run runtime service account access
gcloud secrets add-iam-policy-binding "${SECRET_NAME}" \
  --member="serviceAccount:clinicbook-run-sa@${PROJECT_ID}.iam.gserviceaccount.com" \
  --role="roles/secretmanager.secretAccessor" \
  --project="${PROJECT_ID}"

# 3. Mount as an env var on PROD Cloud Run (preserves all existing secrets & env vars)
gcloud run services update brightsmile-backend \
  --region=asia-south1 \
  --project="${PROJECT_ID}" \
  --update-secrets="${SECRET_NAME}=${SECRET_NAME}:latest"
```

#### Option B — Google Cloud Console UI

1. **Security -> Secret Manager -> Create Secret**
   - **Name:** `MY_API_KEY`
   - **Secret value:** paste value (no extra newline) -> **Create Secret**.
2. Open the secret -> **Permissions** tab -> **Grant Access**
   - **New principals:** `clinicbook-run-sa@eastern-haven-413610.iam.gserviceaccount.com`
   - **Role:** **Secret Manager Secret Accessor** (`roles/secretmanager.secretAccessor`) -> **Save**.
3. **Cloud Run -> `brightsmile-backend` -> Edit & Deploy New Revision**
   - **Variables & Secrets -> Reference a secret**
   - **Secret:** `MY_API_KEY`, **Reference method:** `Exposed as environment variable`, **Name:** `MY_API_KEY`, **Version:** `latest` -> **Deploy**.

> Note: `.github/workflows/deploy.yml` does **not** need any edits for PROD — it only updates the container image and keeps all existing Cloud Run secret mounts intact.

4. **Merge your PR into `main`** — GitHub Actions will automatically build and deploy `brightsmile-backend`.

---

### Step 3 — DEV (`develop`): Create `DEV_` Secret & Declare in `deploy-dev.yml`

Do this **before** merging your PR into `develop`.

1. **Create the `DEV_` secret and grant IAM access in Google Cloud Shell:**
   ```bash
   export PROJECT_ID="eastern-haven-413610"
   export ENV_VAR_NAME="MY_API_KEY"
   export DEV_SECRET_NAME="DEV_${ENV_VAR_NAME}"

   # Read the secret interactively without echoing or saving it in shell history
   IFS= read -r -s -p "Enter DEV secret value: " DEV_SECRET_VALUE && echo

   # 1. Create the DEV secret in Secret Manager (no trailing newline)
   printf '%s' "${DEV_SECRET_VALUE}" | gcloud secrets create "${DEV_SECRET_NAME}" \
     --data-file=- \
     --replication-policy="automatic" \
     --project="${PROJECT_ID}"
   unset DEV_SECRET_VALUE

   # 2. Grant the DEV Cloud Run runtime service account access
   gcloud secrets add-iam-policy-binding "${DEV_SECRET_NAME}" \
     --member="serviceAccount:brightsmile-dev-run-sa@${PROJECT_ID}.iam.gserviceaccount.com" \
     --role="roles/secretmanager.secretAccessor" \
     --project="${PROJECT_ID}"
   ```
   *(Console UI equivalent: same as PROD Option B steps 1–2, using secret name `DEV_MY_API_KEY` and principal `brightsmile-dev-run-sa@eastern-haven-413610.iam.gserviceaccount.com`. You do NOT need to manually edit Cloud Run for DEV.)*

2. **Add the mapping to `.github/workflows/deploy-dev.yml`** under `secrets:`:
   ```yaml
   secrets: |
     DB_URL=DEV_DB_URL:latest
     DB_USERNAME=DEV_DB_USERNAME:latest
     DB_PASSWORD=DEV_DB_PASSWORD:latest
     JWT_SECRET=DEV_JWT_SECRET:latest
     CORS_ALLOWED_ORIGIN_PATTERNS=DEV_CORS_ALLOWED_ORIGIN_PATTERNS:latest
     ADMIN_API_KEY=DEV_ADMIN_API_KEY:latest
     MY_API_KEY=DEV_MY_API_KEY:latest
   ```
3. **Merge your PR into `develop`** — GitHub Actions will build and deploy `brightsmile-backend-dev` with `MY_API_KEY` automatically mounted from `DEV_MY_API_KEY:latest`.

---

## Part 2: Adding a Non-Secret Environment Variable

Use this for non-sensitive values (feature flags, timeouts, public URLs, log levels).

1. **Add the property in code:**
   - `application.yml`: default value (e.g. `booking-window-days: 14`)
   - `application-prod.yml` / `application-dev.yml`: `${BOOKING_WINDOW_DAYS:14}`
2. **PROD (`main`)** — set once on Cloud Run (preserves all other vars/secrets):
   ```bash
   gcloud run services update brightsmile-backend \
     --region=asia-south1 \
     --project=eastern-haven-413610 \
     --update-env-vars="BOOKING_WINDOW_DAYS=21"
   ```
   *(Or in Console: **Cloud Run -> `brightsmile-backend` -> Edit & Deploy New Revision -> Variables & Secrets -> Add Variable**.)*
3. **DEV (`develop`)** — add it to `.github/workflows/deploy-dev.yml` under `env_vars:`:
   ```yaml
   env_vars: |
     SPRING_PROFILES_ACTIVE=dev
     BOOKING_WINDOW_DAYS=21
   ```
4. Merge your PRs to `main` / `develop`.

---

## Part 3: Rotating (Updating) an Existing Secret Value

Because both PROD and DEV reference `:latest`, rotating a secret requires no code or workflow changes:

```bash
export PROJECT_ID="eastern-haven-413610"
export SECRET_NAME="ADMIN_API_KEY"   # or DEV_ADMIN_API_KEY for DEV

# 1. Generate a new random secret and add it directly to Secret Manager without printing it to stdout
# (to rotate to a specific third-party value instead, use `read -r -s` as in Part 1)
openssl rand -hex 32 | tr -d '\n' | gcloud secrets versions add "${SECRET_NAME}" \
  --data-file=- \
  --project="${PROJECT_ID}"
# Retrieve the stored value later via Secret Manager UI or `gcloud secrets versions access latest --secret="${SECRET_NAME}" --project="${PROJECT_ID}"`

# 2. Roll a new Cloud Run revision so running instances pick up :latest
# For PROD:
gcloud run services update brightsmile-backend \
  --region=asia-south1 \
  --project="${PROJECT_ID}" \
  --update-secrets="ADMIN_API_KEY=ADMIN_API_KEY:latest"

# For DEV:
gcloud run services update brightsmile-backend-dev \
  --region=asia-south1 \
  --project="${PROJECT_ID}" \
  --update-secrets="ADMIN_API_KEY=DEV_ADMIN_API_KEY:latest"
```

---

## Troubleshooting

| Error | Cause | Fix |
|---|---|---|
| `Secret projects/.../secrets/DEV_.../versions/latest was not found` | Secret was referenced in `deploy-dev.yml` before creating it in Secret Manager. | Run the `gcloud secrets create` + `add-iam-policy-binding` commands above, then click **Re-run failed jobs** in GitHub Actions. |
| `Permission 'secretmanager.versions.access' denied` | Runtime service account is missing `roles/secretmanager.secretAccessor` on that secret. | Grant `roles/secretmanager.secretAccessor` to `clinicbook-run-sa@...` (PROD) or `brightsmile-dev-run-sa@...` (DEV), then re-run the deploy. |
| `Could not resolve placeholder 'MY_VAR'` on startup | `application-prod.yml` or `application-dev.yml` has `${MY_VAR}` with no default and the env var is not mounted. | Mount the env var/secret on Cloud Run (or add a fallback `${MY_VAR:}` if optional). |
