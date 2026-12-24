# api-gateway

## 1. Purpose and responsibility

The platform's one entry point for API calls: admits only requests with a valid Authentik access token and routes them to the owning service. Does not issue tokens, hold sessions or decide authorization — services check the token again themselves (ADR-013).

## 2. Repository classification

**Service/API** (`REP-CLS-01`).

## 3. Technology/runtime prerequisites

Java 25, Spring Boot 4.2, Spring Cloud Gateway 2026.0 (servlet), Gradle (wrapper included). Docker for the image.

## 4. Local setup

```
./gradlew build
```

## 5. How to run the primary workload

```
IDENTITY_SERVICE_URI=http://localhost:8081 FOOD_SERVICE_URI=http://localhost:8082 \
SPRING_SECURITY_OAUTH2_RESOURCESERVER_JWT_ISSUER_URI=http://auth.localhost/application/o/platform-web/ \
SPRING_SECURITY_OAUTH2_RESOURCESERVER_JWT_JWK_SET_URI=http://auth.localhost/application/o/platform-web/jwks/ \
SPRING_SECURITY_OAUTH2_RESOURCESERVER_JWT_AUDIENCES=platform-web \
./gradlew bootRun   # http://localhost:8080
```

## 6. Canonical commands

| Command | Status |
|---|---|
| `setup` | `./gradlew build -x test` |
| `run` | `./gradlew bootRun` |
| `lint` | N/A — `javac` warnings only until a linter is chosen |
| `test` | `./gradlew test` |
| `build` | `./gradlew bootJar` |
| `package` | `docker build -t api-gateway .` |
| `validate` | `./gradlew build` |

## 7. Configuration contract

Environment only: `IDENTITY_SERVICE_URI` and `FOOD_SERVICE_URI` (required), `SPRING_SECURITY_OAUTH2_RESOURCESERVER_JWT_ISSUER_URI`, `..._JWK_SET_URI`, `..._AUDIENCES`. No secrets; cluster values come from `platform-infrastructure`.

## 8. Main system boundaries and owned interfaces

| Route | Auth | Goes to |
|---|---|---|
| `/api/identity/**` | Bearer JWT (Authentik access token) | `identity-service` with the prefix stripped; the `Authorization` header is passed on unchanged |
| `/api/food/**` | Bearer JWT (Authentik access token) | `food-service` (Shopping + Food) the same way |
| `GET /actuator/health/{liveness,readiness}` | none | probes |

Anything else is 401 without a token and 404 with one. Cluster-internal only (no Ingress); the one caller is `platform-web`'s server side.

## 9. Relevant architecture / ADR documentation

[ADR-001](https://github.com/Travel-Lifestyle-Platform/engineering-ecosystem/blob/main/docs/adr/ADR-001-api-gateway-github-ownership.md) (repository placement), [ADR-013](https://github.com/Travel-Lifestyle-Platform/engineering-ecosystem/blob/main/docs/adr/ADR-013-gateway-identity-authentication-clarification.md) (gateway vs identity), [ADR-016](https://github.com/Travel-Lifestyle-Platform/engineering-ecosystem/blob/main/docs/adr/ADR-016-authentik-authentication.md) (Authentik). Repository-local ADRs: [`docs/adr/`](docs/adr/).

## 10. Deployment or publication entry point

CI ([`.github/workflows/ci.yml`](.github/workflows/ci.yml)) tests, builds, scans (Trivy) and pushes `ghcr.io/baykushevi/api-gateway:<sha>` on `main`. Clusters pull it via `platform-infrastructure` overlays.

## 11. Operational/runbook entry point

`platform-infrastructure/docs/runbooks/`. Readiness: `GET /actuator/health/readiness`.

## 12. Known repository-specific standards and deviations

Lives in the personal account, not the organisation (ADR-001). Only access tokens pass: Authentik's ID token has the same key, issuer and audience and is told apart by the missing `scope` claim. No rate limiting yet. This repository is public: no internal hostnames, IPs or secrets.
