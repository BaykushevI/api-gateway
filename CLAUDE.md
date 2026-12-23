# CLAUDE.md

Purpose: the platform's API entry point — validates the Authentik access token and routes to the owning service (ADR-013).

Classification: Service/API (`REP-CLS-01`).

Canonical commands: `./gradlew bootRun`, `./gradlew test`, `./gradlew build`; `docker build -t api-gateway .`.

Governed by: `000_ENGINEERING_PLAYBOOK.md`, `020_REPOSITORY_STANDARD.md`; platform decisions in `engineering-ecosystem/docs/adr/` (ADR-001, ADR-013, ADR-016).

Constraints and hazards:

- Public repository — never commit secrets, internal hostnames, IPs or home-lab versions.
- No route without token validation; never add a `permitAll` beyond health probes without an ADR.
- No business logic, sessions or authorization decisions here — services re-validate the token (ADR-013).
- Only access tokens pass (`scope` required); keep the ID-token negative test.
