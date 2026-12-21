# Deployment Guide (GitHub Actions -> Artifact Registry -> Cloud Run)

This repository uses GitHub Actions to build, test, containerize, and deploy `brightsmile-backend` to Google Cloud Run, replacing the previous Google Cloud Buildpacks trigger (which failed to resolve Gradle's Java 21 toolchain).

- **GCP Project:** `eastern-haven-413610`
- **Cloud Run Service:** `brightsmile-backend`
- **Region:** `asia-south1`
- **Cloud Run Runtime Service Account:** `clinicbook-run-sa@eastern-haven-413610.iam.gserviceaccount.com`
- **Local tools required:** None. Docker and `gcloud` are not needed on your laptop; everything runs on GitHub-hosted runners and Google Cloud Console (or Cloud Shell).

---

## How the CI/CD Workflows Work

| Workflow | Trigger | What it does |
|---|---|---|
| `.github/workflows/build.yml` | Pull requests | Sets up Java 21 (Temurin) and runs `./gradlew build` (including Testcontainers PostgreSQL 18 tests). |
| `.github/workflows/deploy.yml` | Push to `main`, or manual **Run workflow** (`workflow_dispatch`) | 1. **Build and Test** job: runs `./gradlew build` with Java 21.<br>2. **Deploy** job (runs only if Build and Test succeeds): authenticates to GCP via Workload Identity Federation (OIDC, no JSON keys), builds the multi-stage `Dockerfile`, pushes the image to Artifact Registry, and updates the image on the existing Cloud Run service `brightsmile-backend`. |

### Preserving Existing Cloud Run Configuration

`google-github-actions/deploy-cloudrun@v2` is called with only `service`, `region`, and `image` (no `--set-env-vars`, `--set-secrets`, `--set-cloudsql-instances`, `--service-account`, `--cpu`, `--memory`, or `--no-allow-unauthenticated`). Cloud Run preserves all existing settings on `brightsmile-backend`:

- Runtime service account (`clinicbook-run-sa`)
- Cloud SQL connection
- Secret Manager references (`DB_URL`, `DB_USERNAME`, `DB_PASSWORD`, `FLYWAY_USER`, `FLYWAY_PASSWORD`, `JWT_SECRET`, `CORS_ALLOWED_ORIGIN_PATTERNS`)
- Environment variables (`SPRING_PROFILES_ACTIVE=prod`)
- CPU and memory limits
- Public HTTPS access (`allUsers` with `roles/run.invoker`)

If you ever need to recreate the service from scratch or change those settings from CI, pass `flags:` to `deploy-cloudrun@v2` (for example `--service-account`, `--add-cloudsql-instances`, `--update-env-vars`, `--update-secrets`, `--cpu`, `--memory`, `--allow-unauthenticated`).

---

## One-Time Manual Setup

All placeholders in `<ANGLE_BRACKETS>` must be replaced with values from your Google Cloud account. Do not commit real values or credentials to Git.

### Summary of Manual Steps

1. **Google Cloud Console / Cloud Shell (Manual):** Enable required APIs.
2. **Google Cloud Console / Cloud Shell (Manual):** Create an Artifact Registry Docker repository.
3. **Google Cloud Console / Cloud Shell (Manual):** Create a dedicated GitHub Actions deployment service account and grant IAM roles.
4. **Google Cloud Console / Cloud Shell (Manual):** Create a Workload Identity Pool and OIDC Provider for GitHub, and bind this repository to the deployment service account.
5. **Google Cloud Console (Manual):** Disable or delete the existing Google Cloud Build trigger to prevent duplicate or failing deployments.
6. **GitHub Repository Settings (Manual):** Add the required secrets and variable.

> Tip: You can perform the GCP steps either in the **Google Cloud Console UI** or in **Google Cloud Shell** (browser-based terminal in the Console — no local `gcloud` installation needed).

---

### Step 1: Enable Required GCP APIs (Manual in Google Cloud Console)

In **Google Cloud Console -> APIs & Services -> Library** (project `eastern-haven-413610`), enable:

- IAM Service Account Credentials API (`iamcredentials.googleapis.com`)
- Security Token Service API (`sts.googleapis.com`)
- Artifact Registry API (`artifactregistry.googleapis.com`)
- Cloud Run Admin API (`run.googleapis.com`)

Equivalent Cloud Shell command:

```bash
gcloud services enable \
  iamcredentials.googleapis.com \
  sts.googleapis.com \
  artifactregistry.googleapis.com \
  run.googleapis.com \
  --project=eastern-haven-413610
```

---

### Step 2: Create an Artifact Registry Repository (Manual in Google Cloud Console)

1. Open **Artifact Registry -> Repositories -> Create Repository**.
2. Set:
   - **Name:** `<ARTIFACT_REGISTRY_REPO>` (e.g. `brightsmile`)
   - **Format:** `Docker`
   - **Mode:** `Standard`
   - **Location type:** `Region` -> `asia-south1`
3. Click **Create**.

Equivalent Cloud Shell command:

```bash
gcloud artifacts repositories create <ARTIFACT_REGISTRY_REPO> \
  --repository-format=docker \
  --location=asia-south1 \
  --description="Docker images for brightsmile-backend" \
  --project=eastern-haven-413610
```

Images will be pushed to:

```text
asia-south1-docker.pkg.dev/eastern-haven-413610/<ARTIFACT_REGISTRY_REPO>/brightsmile-backend:<GITHUB_SHA>
```

---

### Step 3: Create the Deployment Service Account and Grant IAM Roles (Manual in Google Cloud Console)

Create a dedicated service account for GitHub Actions deployments (separate from the Cloud Run runtime service account `clinicbook-run-sa`).

1. Open **IAM & Admin -> Service Accounts -> Create Service Account**.
2. Set **Service account ID** to `<DEPLOY_SA_NAME>` (e.g. `github-actions-deploy`).
   Its full email will be:
   ```text
   <DEPLOY_SA_NAME>@eastern-haven-413610.iam.gserviceaccount.com
   ```
3. **Do not create any JSON keys.**
4. Grant the following IAM roles:

| Role | Scope / Target Resource | Why it is needed |
|---|---|---|
| `roles/run.admin` | Project `eastern-haven-413610` | Deploy new revisions to Cloud Run service `brightsmile-backend` |
| `roles/artifactregistry.writer` | Artifact Registry repo `<ARTIFACT_REGISTRY_REPO>` (or project `eastern-haven-413610`) | Push container images to Artifact Registry |
| `roles/iam.serviceAccountUser` | Service account `clinicbook-run-sa@eastern-haven-413610.iam.gserviceaccount.com` | Allow deploying revisions that run as `clinicbook-run-sa` |

Equivalent Cloud Shell commands:

```bash
export PROJECT_ID="eastern-haven-413610"
export DEPLOY_SA_NAME="<DEPLOY_SA_NAME>"
export DEPLOY_SA_EMAIL="${DEPLOY_SA_NAME}@${PROJECT_ID}.iam.gserviceaccount.com"
export RUNTIME_SA_EMAIL="clinicbook-run-sa@${PROJECT_ID}.iam.gserviceaccount.com"
export ARTIFACT_REGISTRY_REPO="<ARTIFACT_REGISTRY_REPO>"

# Create the deployment service account
gcloud iam service-accounts create "${DEPLOY_SA_NAME}" \
  --display-name="GitHub Actions Cloud Run Deployer" \
  --project="${PROJECT_ID}"

# 1. Cloud Run Admin on the project
gcloud projects add-iam-policy-binding "${PROJECT_ID}" \
  --member="serviceAccount:${DEPLOY_SA_EMAIL}" \
  --role="roles/run.admin"

# 2. Artifact Registry Writer on the Docker repository
gcloud artifacts repositories add-iam-policy-binding "${ARTIFACT_REGISTRY_REPO}" \
  --location=asia-south1 \
  --project="${PROJECT_ID}" \
  --member="serviceAccount:${DEPLOY_SA_EMAIL}" \
  --role="roles/artifactregistry.writer"

# 3. Service Account User on the Cloud Run runtime service account
gcloud iam service-accounts add-iam-policy-binding "${RUNTIME_SA_EMAIL}" \
  --project="${PROJECT_ID}" \
  --member="serviceAccount:${DEPLOY_SA_EMAIL}" \
  --role="roles/iam.serviceAccountUser"
```

---

### Step 4: Configure Workload Identity Federation for GitHub OIDC (Manual in Google Cloud Console)

First, note your GCP **Project Number** (`<PROJECT_NUMBER>`) from **Cloud Console -> Dashboard** (or `gcloud projects describe eastern-haven-413610 --format='value(projectNumber)'`).

#### 4a. Create a Workload Identity Pool

1. Open **IAM & Admin -> Workload Identity Federation -> Create Pool**.
2. Set:
   - **Name / Pool ID:** `<WIF_POOL_ID>` (e.g. `github-actions-pool`)
3. Click **Continue**.

#### 4b. Add an OIDC Provider for GitHub

1. Under **Add a provider to pool**:
   - **Provider type:** `OpenID Connect (OIDC)`
   - **Provider ID:** `<WIF_PROVIDER_ID>` (e.g. `github-provider`)
   - **Issuer (URL):** `https://token.actions.githubusercontent.com`
   - **Audiences:** Default audience
2. Under **Configure provider attributes**, map:
   - `google.subject` = `assertion.sub`
   - `attribute.actor` = `assertion.actor`
   - `attribute.repository` = `assertion.repository`
   - `attribute.repository_owner` = `assertion.repository_owner`
   - `attribute.ref` = `assertion.ref`
3. Under **Attribute conditions**, restrict tokens to `main` on this repository:
   ```cel
   assertion.repository == 'abhishekyavi/brightsmile-backend' && assertion.ref == 'refs/heads/main'
   ```
4. Click **Save**.

#### 4c. Bind the GitHub Repository to the Deployment Service Account

Grant `roles/iam.workloadIdentityUser` on `<DEPLOY_SA_NAME>@eastern-haven-413610.iam.gserviceaccount.com` to the principal set for `abhishekyavi/brightsmile-backend`:

```text
principalSet://iam.googleapis.com/projects/<PROJECT_NUMBER>/locations/global/workloadIdentityPools/<WIF_POOL_ID>/attribute.repository/abhishekyavi/brightsmile-backend
```

Equivalent Cloud Shell commands for 4a–4c:

```bash
export PROJECT_ID="eastern-haven-413610"
export PROJECT_NUMBER="<PROJECT_NUMBER>"
export WIF_POOL_ID="<WIF_POOL_ID>"
export WIF_PROVIDER_ID="<WIF_PROVIDER_ID>"
export DEPLOY_SA_EMAIL="<DEPLOY_SA_NAME>@${PROJECT_ID}.iam.gserviceaccount.com"
export GITHUB_REPO="abhishekyavi/brightsmile-backend"

# Create Workload Identity Pool
gcloud iam workload-identity-pools create "${WIF_POOL_ID}" \
  --project="${PROJECT_ID}" \
  --location="global" \
  --display-name="GitHub Actions Pool"

# Create OIDC Provider for GitHub
gcloud iam workload-identity-pools providers create-oidc "${WIF_PROVIDER_ID}" \
  --project="${PROJECT_ID}" \
  --location="global" \
  --workload-identity-pool="${WIF_POOL_ID}" \
  --display-name="GitHub Actions Provider" \
  --issuer-uri="https://token.actions.githubusercontent.com" \
  --attribute-mapping="google.subject=assertion.sub,attribute.actor=assertion.actor,attribute.repository=assertion.repository,attribute.repository_owner=assertion.repository_owner,attribute.ref=assertion.ref" \
  --attribute-condition="assertion.repository == '${GITHUB_REPO}' && assertion.ref == 'refs/heads/main'"

# Allow this GitHub repository to impersonate the deployment service account
gcloud iam service-accounts add-iam-policy-binding "${DEPLOY_SA_EMAIL}" \
  --project="${PROJECT_ID}" \
  --role="roles/iam.workloadIdentityUser" \
  --member="principalSet://iam.googleapis.com/projects/${PROJECT_NUMBER}/locations/global/workloadIdentityPools/${WIF_POOL_ID}/attribute.repository/${GITHUB_REPO}"
```

Copy the full Workload Identity Provider resource name for Step 6:

```text
projects/<PROJECT_NUMBER>/locations/global/workloadIdentityPools/<WIF_POOL_ID>/providers/<WIF_PROVIDER_ID>
```

---

### Step 5: Disable the Existing Google Cloud Build Trigger (Manual in Google Cloud Console)

To avoid duplicate deployments and failing Buildpacks builds on every push to `main`:

1. Open **Google Cloud Console -> Cloud Build -> Triggers** (project `eastern-haven-413610`, check both `global` and `asia-south1` regions).
2. Locate the trigger connected to `abhishekyavi/brightsmile-backend` (created when continuous deployment was enabled on Cloud Run).
3. Click the three-dots menu (**⋮**) and select **Disable** (or **Delete** once GitHub Actions deployment is verified).

---

### Step 6: Configure GitHub Secrets and Variables (Manual in GitHub)

In your GitHub repository (`abhishekyavi/brightsmile-backend`), go to **Settings -> Secrets and variables -> Actions**:

#### Repository Secrets (**Secrets** tab)

| Name | Value |
|---|---|
| `WORKLOAD_IDENTITY_PROVIDER` | `projects/<PROJECT_NUMBER>/locations/global/workloadIdentityPools/<WIF_POOL_ID>/providers/<WIF_PROVIDER_ID>` |
| `DEPLOY_SERVICE_ACCOUNT` | `<DEPLOY_SA_NAME>@eastern-haven-413610.iam.gserviceaccount.com` |

#### Repository Variables (**Variables** tab)

| Name | Value |
|---|---|
| `ARTIFACT_REGISTRY_REPO` | `<ARTIFACT_REGISTRY_REPO>` (the repository name created in Step 2, e.g. `brightsmile`) |

---

## Verifying Deployment

1. Push a commit to `main` (or open **Actions -> Build and Deploy to Cloud Run -> Run workflow** in GitHub).
2. Confirm the **Build and Test** job passes before the **Build Image and Deploy to Cloud Run** job starts.
3. Confirm the new revision is serving traffic in **Cloud Run -> `brightsmile-backend` -> Revisions**, with `clinicbook-run-sa`, Cloud SQL connection, Secret Manager variables, and `SPRING_PROFILES_ACTIVE=prod` intact.
