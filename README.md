# TaskHub — Task Management API

A team task-management backend built with **Java 25** and **Spring Boot 4.1**. Teams create projects, add
members with per-project roles, track tasks through a simple workflow, and get notified in real time
over a gRPC stream.

The project is built incrementally across five sessions, each delivering a tested, working slice.
The full specification lives in [`SPEC.md`](SPEC.md); the current session's plan is in
[`tasks/plan.md`](tasks/plan.md) and [`tasks/todo.md`](tasks/todo.md).

## Status

| Session | Module | Scope | Status |
|---|---|---|---|
| 1 | `core-api` | Project & Task REST API, PostgreSQL + Flyway | 🚧 In progress |
| 2 | `identity` | Users, JWT (RS256), global + per-project roles | ⏳ Planned |
| 3 | `notifications` | gRPC notification-service with server streaming | ⏳ Planned |
| 4 | `delivery` | Docker images, docker-compose, GitHub Actions CI | ⏳ Planned |
| 5 | `platform` | Kubernetes, Flux GitOps, observability | ⏳ Planned |

**Session 1 progress:**

- [x] Task 1 — Build bootstrap (Gradle multi-project, Java 25 toolchain, Testcontainers, health probes)
- [x] Task 2 — Create and get projects
- [x] Task 3 — List, update and delete projects
- [ ] Task 4 — Create and get tasks (with `KEY-n` numbering)
- [ ] Task 5 — List tasks with filters, paging and sorting
- [ ] Task 6 — Update tasks, status transitions, delete
- [ ] Task 7 — Quality gates (ArchUnit, JaCoCo 80%)

## Tech Stack

| Concern | Choice |
|---|---|
| Language / runtime | Java 25, virtual threads |
| Framework | Spring Boot 4.1 (Spring MVC, Spring Data JPA, Bean Validation, Actuator) |
| Database | PostgreSQL 18, schema managed by Flyway |
| Build | Gradle 9 (Kotlin DSL), version catalog, Spotless (palantir-java-format) |
| Testing | JUnit 5, AssertJ, Mockito, Spring `MockMvcTester`, Testcontainers |
| Planned | Spring Security + JWT, gRPC, Docker, GitHub Actions, Kubernetes, Flux, OpenTelemetry |

## Getting Started

### Prerequisites

- **JDK 17 or newer** to run Gradle. You do *not* need JDK 25 installed — Gradle's toolchain support
  downloads it automatically on the first build.
- **Docker** (Docker Desktop on Windows/macOS), running. Used for the local database and for integration tests.

### Run the application

```bash
./gradlew :task-service:bootRun        # Windows: .\gradlew.bat :task-service:bootRun
```

Spring Boot's Docker Compose support starts PostgreSQL from [`compose.yaml`](compose.yaml)
automatically and connects to it. The database container keeps running after the app stops;
`docker compose down` stops it (add `-v` to also delete its data).

| Port | Purpose |
|---|---|
| `8080` | REST API |
| `8081` | Management (Actuator): `/actuator/health`, `/actuator/health/liveness`, `/actuator/health/readiness` |

```bash
curl localhost:8081/actuator/health
# {"groups":["liveness","readiness"],"status":"UP"}
```

The local database password defaults to a development-only value. To override it, create a
`.env` file (git-ignored) next to `compose.yaml`:

```dotenv
POSTGRES_PASSWORD=choose-your-own
```

## API

Base path: `/api/v1`. All request and response bodies are JSON.

### Implemented endpoints

| Method | Path | Description | Success |
|---|---|---|---|
| `POST` | `/api/v1/projects` | Create a project | `201 Created` + `Location` header |
| `GET` | `/api/v1/projects` | List projects, paged | `200 OK` |
| `GET` | `/api/v1/projects/{id}` | Get a project by id | `200 OK` |
| `PATCH` | `/api/v1/projects/{id}` | Change name and/or description | `200 OK` |
| `DELETE` | `/api/v1/projects/{id}` | Delete a project | `204 No Content` |

### Create a project

```bash
curl -i -X POST localhost:8080/api/v1/projects \
  -H 'Content-Type: application/json' \
  -d '{"key": "TH", "name": "TaskHub", "description": "Team task tracking"}'
```

```http
HTTP/1.1 201
Location: http://localhost:8080/api/v1/projects/01a24d1f-b133-7ea4-b7c3-c389259bd5a4
```
```json
{
  "id": "01a24d1f-b133-7ea4-b7c3-c389259bd5a4",
  "key": "TH",
  "name": "TaskHub",
  "description": "Team task tracking",
  "createdAt": "2026-12-06T20:50:52.342293100Z",
  "updatedAt": "2026-12-06T20:50:52.342293100Z",
  "version": 0
}
```

| Field | Rules |
|---|---|
| `key` | Required, 2–10 uppercase letters (`A-Z`), unique. Prefix for task keys such as `TH-42`. |
| `name` | Required, not blank, max 100 characters. |
| `description` | Optional, max 10,000 characters. |

IDs are [UUIDv7](https://www.rfc-editor.org/rfc/rfc9562#section-5.7): unguessable but time-ordered,
which keeps database index inserts efficient. `version` supports optimistic locking on updates.

### Get a project

```bash
curl localhost:8080/api/v1/projects/01a24d1f-b133-7ea4-b7c3-c389259bd5a4
```

### List projects

```bash
curl "localhost:8080/api/v1/projects?page=0&size=20"
```

```json
{
  "content": [
    {
      "id": "01a24d1f-b133-7ea4-b7c3-c389259bd5a4",
      "key": "TH",
      "name": "TaskHub",
      "description": "Team task tracking",
      "createdAt": "2026-12-06T20:50:52.342293100Z",
      "updatedAt": "2026-12-06T20:50:52.342293100Z",
      "version": 0
    }
  ],
  "page": { "size": 20, "number": 0, "totalElements": 1, "totalPages": 1 }
}
```

- `page` starts at 0. `size` defaults to 20, and values above 100 are capped at 100.
- The order is fixed: oldest project first (`createdAt` ascending, then `id`). A `sort` parameter is ignored.

### Update a project

```bash
curl -X PATCH localhost:8080/api/v1/projects/01a24d1f-b133-7ea4-b7c3-c389259bd5a4 \
  -H 'Content-Type: application/json' \
  -d '{"name": "TaskHub API", "version": 0}'
```

PATCH changes only the fields you send:

| Field | Rules |
|---|---|
| `version` | Required. Must equal the project's current `version`, otherwise `409 Conflict`. |
| `name` | Optional. If sent: not blank, max 100 characters. |
| `description` | Optional. If sent: max 10,000 characters. `""` clears the description (returned as `null`). |

- A missing or `null` field is left unchanged.
- `key` can't be changed. A `key` in the body is ignored.
- A successful change increases `version` by 1. A PATCH that changes nothing keeps `version` and `updatedAt` as they were.
- If two clients update the same `version` at the same time, one gets `200` and the other `409`. The loser should reload the project and retry with the new `version`.

### Delete a project

```bash
curl -i -X DELETE localhost:8080/api/v1/projects/01a24d1f-b133-7ea4-b7c3-c389259bd5a4
# HTTP/1.1 204
```

### Errors

Every error is returned as an [RFC 9457](https://www.rfc-editor.org/rfc/rfc9457) Problem Detail with
`Content-Type: application/problem+json`. The `type` field is a stable, machine-readable error code.

| Status | `type` | When |
|---|---|---|
| `400` | `/problems/validation` | Invalid request fields — see `errors` |
| `400` | *(none)* | Malformed JSON, or a path id that is not a UUID |
| `404` | `/problems/not-found` | The resource does not exist |
| `409` | `/problems/conflict` | A project with the same `key` already exists, or a PATCH sent a stale `version` |

Validation error example:

```json
{
  "type": "/problems/validation",
  "title": "Validation failed",
  "status": 400,
  "detail": "Request has invalid fields.",
  "instance": "/api/v1/projects",
  "errors": [
    { "field": "key", "message": "must be 2-10 uppercase letters" },
    { "field": "name", "message": "must not be blank" }
  ]
}
```

Validation messages follow the request's `Accept-Language` header.

## Testing

```bash
./gradlew test               # unit + web-slice tests — fast, no Docker needed
./gradlew integrationTest    # full-stack tests against PostgreSQL 18 in Testcontainers (Docker required)
./gradlew build              # everything: compile (-Werror), formatting check, all tests
./gradlew spotlessApply      # auto-format the code
```

The suite follows the test pyramid:

| Level | Example | What it proves |
|---|---|---|
| Unit | `ProjectServiceTest` | Business rules, with the repository mocked — no Spring, milliseconds |
| Web slice | `ProjectControllerTest` (`@WebMvcTest`) | The HTTP contract: status codes, validation, Problem Details |
| Integration | `ProjectApiIT` (`@SpringBootTest` + Testcontainers) | Controller → service → JPA → Flyway-migrated PostgreSQL fit together |

Tests never use an in-memory database substitute: integration tests run against the same PostgreSQL
version as production.

## Project Structure

```
├── SPEC.md                    # Specification: scope, decisions, acceptance criteria
├── tasks/                     # Current implementation plan and task checklist
├── compose.yaml               # Local PostgreSQL
├── build.gradle.kts           # Shared build conventions (toolchain, formatting, compiler flags)
├── gradle/libs.versions.toml  # Dependency version catalog
└── task-service/
    └── src/
        ├── main/java/com/taskhub/tasks/
        │   ├── common/        # Cross-cutting: exception → Problem Detail mapping
        │   └── project/       # Project feature: controller, service, repository, entity, DTOs
        ├── main/resources/
        │   ├── application.yaml
        │   └── db/migration/  # Flyway migrations (V1__..., V2__...)
        ├── test/              # Unit and web-slice tests (*Test)
        └── integrationTest/   # Testcontainers tests (*IT)
```

## Design Principles

- **Package by feature.** Each feature (`project`, later `task`, `identity`) holds its own controller,
  service, repository and DTOs. Most classes are package-private, so features can only use each
  other's deliberate public API.
- **DTOs at the boundary.** The API exchanges Java records; JPA entities never leave the service layer.
- **Layered responsibilities.** Controllers handle HTTP, services own business rules and transactions,
  repositories handle persistence.
- **Validation in depth.** Bean Validation gives clear `400` responses; database constraints protect
  data integrity regardless of the code path.
- **Schema as code.** Flyway owns the schema; Hibernate only validates it (`ddl-auto=validate`).
- **Test first.** Every behaviour is pinned by a test before or alongside the implementation.

See [`SPEC.md`](SPEC.md) for the complete set of decisions, boundaries and the roadmap.

## Contributing

Development is issue-driven and goes through pull requests. Each task has its own GitHub Issue and
its own branch named `<type>/<issue-number>-<short-description>`, where `<type>` is `feat`, `fix` or
`chore` (e.g. `feat/123-short-description`). It is merged by a human
reviewer through a pull request that closes the issue. Nothing is pushed directly to `main`. The
full rules are in [`CLAUDE.md`](CLAUDE.md), and the templates are in [`.github/`](.github/).
