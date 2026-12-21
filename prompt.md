I have an existing Spring Boot backend application
called brightsmile-backend.

Technology stack:
- Java 21
- Spring Boot 4.2.0
- Gradle 9.9.4
- PostgreSQL
- Google Cloud SQL
- Google Secret Manager
- Google Cloud Run

GCP project:
eastern-haven-413610

Cloud Run service:
brightsmile-backend

Region:
asia-south1

Current problem:
I configured continuous deployment from GitHub
to Cloud Run using Google Cloud Buildpacks.

The Cloud Build fails with:

Cannot find a Java installation matching:
languageVersion=21

Toolchain download repositories have not been configured.

I want to replace the current build process with
a GitHub Actions CI/CD workflow.

Requirements:

1. Create a GitHub Actions workflow under:
   .github/workflows/deploy.yml

2. Trigger the workflow when changes are pushed
   to the main branch.

3. Configure Java 21 using Eclipse Temurin
   and actions/setup-java.

4. Use the existing Gradle wrapper to build
   the Spring Boot application.

5. Run automated tests before deployment.

6. Build a production container image using
   a GitHub-hosted runner.

7. Do not require Docker or Google Cloud CLI
   on my local laptop.

8. Push the container image to Google Artifact Registry.

9. Deploy the image to the existing Cloud Run service:
   brightsmile-backend

10. Use Google Workload Identity Federation
    with GitHub Actions OIDC authentication.

11. Do not create or store GCP service account
    JSON keys in GitHub.

12. Preserve the existing Cloud Run configuration:
    - Service account: clinicbook-run-sa
    - Region: asia-south1
    - Cloud SQL connection
    - Secret Manager references
    - SPRING_PROFILES_ACTIVE=prod
    - CPU and memory settings
    - Public HTTPS access

13. Do not hardcode database credentials,
    JWT secrets, or other sensitive values.

14. Do not modify application business logic.

15. Prefer using the existing Gradle build
    configuration.

16. If a Dockerfile is necessary, create a
    production-ready multi-stage Dockerfile
    compatible with Java 21.

17. Configure the workflow to deploy only
    after the build and tests succeed.

18. Avoid duplicate deployments from the
    existing Google Cloud Build trigger.

19. Provide step-by-step instructions for
    configuring:
    - GCP Workload Identity Pool
    - Workload Identity Provider
    - GitHub repository permissions
    - Artifact Registry
    - Deployment service account IAM roles

20. Explain which steps require manual
    configuration in Google Cloud Console.

IMPORTANT:
Do not invent GCP resource identifiers.
Use placeholders for values that must be
obtained from my Google Cloud account.

First inspect the existing repository and
Gradle configuration, then implement the
workflow with minimal changes.
