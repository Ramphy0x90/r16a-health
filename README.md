# Pulse

Pulse is a self-hosted uptime and health monitor. It checks websites and APIs over HTTP(S), open TCP ports and
TLS certificates, accepts heartbeats from jobs, and sends alerts to Telegram chats and email lists.

- Spring Boot 4.2 backend on Java 25, with Flyway, JPA for configuration and JdbcClient for results.
- Angular 22 web app, standalone components, signals, zoneless change detection, OnPush everywhere.
- PostgreSQL 15 for everything, including sessions, rate limits and the alert outbox.
- Docker images, compose for one host, Kubernetes manifests, and a GitHub Actions workflow.

## Documentation

| Document | For |
|---|---|
| [docs/SPEC.md](docs/SPEC.md) | What the system does, including safety rules and the contrast table |
| [docs/DECISIONS.md](docs/DECISIONS.md) | Why it is built this way. Read the REVIEW items first |
| [docs/OPERATING.md](docs/OPERATING.md) | Running it, backups, key rotation, verifying a deployment |
| [CLAUDE.md](CLAUDE.md) | Working conventions for contributors and coding agents |

## Quick start (whole stack in containers)

```sh
cd deploy/compose
cp .env.example .env        # add PULSE_ENCRYPTION_KEY
docker compose --profile stack up -d --build
```

Then open http://localhost:8080. This is a local run only. Production runs on Kubernetes, see
[docs/OPERATING.md](docs/OPERATING.md).

## Development

```sh
docker compose -f deploy/compose/docker-compose.yml up -d --build   # database, then the schema is applied
cd backend && ./mvnw spring-boot:run -Dspring-boot.run.profiles=dev  # the server on port 8081
cd web && npm start                                                   # second terminal
```

Run the backend from IntelliJ with the same profile (`dev`) and working directory (`backend`).
The database settings and a dev-only encryption key are in `application-dev.properties`. That key is not a secret,
and the production profile never loads the file.

To run the whole stack in containers on http://localhost:8080, add `--profile stack` to the compose command.

## Checks

```sh
cd backend && ./mvnw verify                  # unit tests, and the end to end class when PULSE_TEST_DATABASE_URL is set
cd web && npm run format:check && npm run typecheck && npm run lint && npm test && npm run build
kubeconform -strict deploy/k8s/backend.yaml deploy/k8s/web.yaml deploy/k8s/ingress.yaml
```

## Layout

```
backend/       Spring Boot service, Flyway migrations, Dockerfile
web/           Angular app, nginx config and Dockerfile
packages/      Shared design tokens (CSS only)
deploy/        compose files, Kubernetes manifests and provisioning SQL
docs/          SPEC, DECISIONS, OPERATING
.github/       CI and deploy workflow
.claude/       Agents and skills installed from r16a-ai-skills-and-agents
```

## Licence

Not yet chosen. Until one is added, all rights are reserved.
