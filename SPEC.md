# Spec: TaskHub — V1

Status: approved · Last updated: 2026-12-08

TaskHub is a team task-management backend. Teams create **projects**, add **members** with
per-project roles, and track **tasks** through a simple workflow. Users get notified in real time
over a gRPC stream when tasks they care about change. The system is built in **5 sessions**,
one per module, and every session ends with something that works and has been tested.

---

## 0. Capability Map

| Session | Module id | Responsibility | Depends on |
|---|---|---|---|
| 1 | `core-api` | Initializr bootstrap, Project & Task domain, REST API, PostgreSQL + Flyway | — |
| 2 | `identity` | Users, self-issued JWT (RS256), global + per-project roles, authorization | core-api |
| 3 | `notifications` | `notification-service`: gRPC Publish + server-streaming Subscribe, persistence, replay | core-api, identity |
| 4 | `delivery` | Container images, docker-compose, GitHub Actions CI + image publishing | core-api, identity, notifications |
| 5 | `platform` | Kubernetes (Kustomize), Flux GitOps, observability (metrics, traces, logs, alerts) | delivery |

Build order: `core-api` → `identity` → `notifications` → `delivery` → `platform`

**Cross-cutting (applies to every session):** the testing strategy (§6), code style (§5) and
boundaries (§7). Each session ships its own tests at the levels §6 sets.

### Assumptions (correct these before approving)
1. One monorepo containing a Gradle multi-project build: `task-service`, `notification-service`, `proto`.
2. `task-service` sends events to `notification-service` with a direct gRPC call. V1 has no message broker.
3. REST only, no frontend. Errors use RFC 9457 `ProblemDetail`. URLs are versioned under `/api/v1`.
4. Anyone can register (self-registration). The first ADMIN is created at startup from environment variables.
5. Images are published to GitHub Container Registry (GHCR). Kubernetes runs on a local **kind** cluster.
6. Basic Actuator health endpoints come in Session 1, because Kubernetes probes need them. The full observability stack comes in Session 5.

---

## 1. Objective

**Users:** small software teams (2–50 people) who need a lightweight task tracker with an API they
can script against and live notifications.

**User stories**
- As a user I can register, log in, and get a token that lets me call the API.
- As a user I can create a project, which makes me its OWNER, and invite teammates as MEMBER or VIEWER.
- As a project member I can create, update, assign and move tasks through `TODO → IN_PROGRESS → IN_REVIEW → DONE`.
- As a user I can open a gRPC stream and receive a notification within ~1 s when a task assigned to
  me or reported by me changes. If I reconnect, I get the notifications I missed.
- As an operator I can deploy by merging to `main`: CI builds the images and Flux rolls them out.
  I can see request rates, errors, latency and traces in Grafana.

**What success looks like:** all five sessions' acceptance criteria pass, `./gradlew build` is green
in CI, and a fresh kind cluster bootstrapped with Flux runs the whole system with dashboards populated.

## 2. Tech Stack

| Concern | Choice |
|---|---|
| Language / runtime | Java 25 (Temurin), virtual threads enabled (`spring.threads.virtual.enabled=true`) |
| Framework | Spring Boot 4.1.x, bootstrapped from start.spring.io |
| Build | Gradle (Kotlin DSL, wrapper ≥ 9.1 for Java 25), version catalog `gradle/libs.versions.toml` |
| Web | Spring MVC, Bean Validation, `ProblemDetail` |
| Persistence | Spring Data JPA (Hibernate), PostgreSQL 18, Flyway; `ddl-auto=validate` |
| Security | Spring Security, OAuth2 Resource Server, `NimbusJwtEncoder` (RS256), `DelegatingPasswordEncoder` (bcrypt default) |
| RPC | Spring gRPC (`org.springframework.grpc`) + protobuf, server streaming; `buf` for lint/breaking checks |
| Testing | JUnit Jupiter, AssertJ, Mockito, Spring Boot Test, Testcontainers (`@ServiceConnection`), ArchUnit, JaCoCo |
| Formatting | Spotless + palantir-java-format |
| Containers | Multi-stage Dockerfiles, `eclipse-temurin:25-jre` base, non-root; `compose.yaml` |
| CI | GitHub Actions; images to `ghcr.io`; Dependabot |
| Deploy | kind, Kustomize, Flux v2 (incl. image automation), SOPS + age for secrets, CloudNativePG |
| Observability | Actuator, Micrometer (Prometheus registry), OpenTelemetry tracing (OTLP), structured JSON logs; kube-prometheus-stack, Grafana Tempo, Loki, Grafana Alloy |

Library versions come from the Spring Boot BOM wherever possible. Anything outside the BOM is pinned in the version catalog.

## 3. Commands

Run from the repo root. On Windows use `.\gradlew.bat` instead of `./gradlew`.

```bash
# Build & verify
./gradlew build                                   # compile + unit/slice tests + integrationTest + spotlessCheck + jacoco gate
./gradlew test                                    # unit + slice tests only (fast)
./gradlew integrationTest                         # Testcontainers-backed tests (needs Docker)
./gradlew spotlessApply                           # format
./gradlew :proto:generateProto                    # regenerate gRPC stubs
buf lint proto && buf breaking proto --against '.git#branch=main,subdir=proto'

# Run locally
docker compose up -d postgres                     # DB only
./gradlew :task-service:bootRun                   # http://localhost:8080, mgmt :8081
./gradlew :notification-service:bootRun           # gRPC :9090, mgmt :8082
docker compose up --build                         # everything in containers (Session 4)

# Smoke checks
curl -s localhost:8081/actuator/health
grpcurl -plaintext -H "authorization: Bearer $TOKEN" -d '{}' localhost:9090 taskhub.notification.v1.NotificationService/Subscribe

# Kubernetes (Session 5)
kind create cluster --name taskhub --config deploy/kind/cluster.yaml
flux bootstrap github --owner=<gh-owner> --repository=<repo> --branch=main --path=deploy/clusters/dev --personal
flux get kustomizations -A && flux get helmreleases -A
kubectl -n taskhub port-forward svc/task-service 8080:80
```

Bootstrap command (Session 1, run once per service, then fold into the multi-project layout):
```bash
curl -s https://start.spring.io/starter.zip \
  -d type=gradle-project-kotlin -d language=java -d javaVersion=25 -d bootVersion=<latest 4.1.x> \
  -d groupId=com.taskhub -d artifactId=task-service -d packageName=com.taskhub.tasks \
  -d dependencies=web,data-jpa,validation,postgresql,flyway,actuator,testcontainers,docker-compose \
  -o task-service.zip
```

## 4. Project Structure

```
/                                   repo root
├── SPEC.md                         this file (source of truth)
├── settings.gradle.kts             includes proto, task-service, notification-service
├── build.gradle.kts                shared conventions (toolchain 25, spotless, jacoco)
├── gradle/libs.versions.toml       version catalog
├── compose.yaml                    local Postgres + both services (S4)
├── proto/                          .proto files + generated stubs (java-library)
│   └── src/main/proto/taskhub/notification/v1/notification.proto
├── task-service/
│   ├── Dockerfile
│   └── src/
│       ├── main/java/com/taskhub/tasks/
│       │   ├── project/            Project feature: controller, service, repository, entity, dto
│       │   ├── task/               Task feature
│       │   ├── identity/           Users, auth, membership, security config (S2)
│       │   ├── notify/             gRPC client publishing events (S3)
│       │   └── common/             error handling, paging, config
│       ├── main/resources/db/migration/   V<n>__<description>.sql
│       ├── test/java/...           unit + slice tests (*Test)
│       └── integrationTest/java/...       Testcontainers tests (*IT)
├── notification-service/           same layout, base package com.taskhub.notifications
├── .github/workflows/              ci.yml, release.yml (S4); dependabot.yml
├── deploy/                         (S5)
│   ├── kind/cluster.yaml
│   ├── clusters/dev/               Flux entrypoint: infrastructure → monitoring → apps
│   ├── infrastructure/             CloudNativePG, SOPS secrets, namespaces
│   ├── monitoring/                 kube-prometheus-stack, Tempo, Loki, Alloy, dashboards, alerts
│   └── apps/{base,overlays/dev}/   task-service, notification-service
└── docs/adr/                       architecture decision records (NNNN-title.md)
```

## 5. Code Style

- Code is organized **by feature, not by layer**. Each package holds its own controller, service, repository, entity and DTOs. `common` holds only cross-cutting pieces. ArchUnit enforces this (§6).
- DTOs are Java `records` and are never JPA entities. Entities never leave the service layer.
- Use constructor injection only. Don't use Lombok. Don't use field `@Autowired`.
- Types use `PascalCase`, methods and fields use `camelCase`, constants use `UPPER_SNAKE`. REST paths are plural, kebab-case nouns. JSON uses camelCase.
- Throw domain exceptions (`TaskNotFoundException`, `InvalidStatusTransitionException`). One `@RestControllerAdvice` maps them to `ProblemDetail`.
- Every table has a `version` column for optimistic locking. A stale `version` in a PATCH returns `409`.
- Formatting is palantir-java-format through Spotless. CI fails when the code isn't formatted.

```java
package com.taskhub.tasks.task;

@RestController
@RequestMapping("/api/v1/projects/{projectId}/tasks")
class TaskController {

    private final TaskService taskService;

    TaskController(TaskService taskService) {
        this.taskService = taskService;
    }

    @PostMapping
    ResponseEntity<TaskResponse> create(@PathVariable UUID projectId,
                                        @Valid @RequestBody CreateTaskRequest request,
                                        UriComponentsBuilder uri) {
        TaskResponse created = taskService.create(projectId, request);
        return ResponseEntity
                .created(uri.path("/api/v1/tasks/{id}").build(created.id()))
                .body(created);
    }
}

record CreateTaskRequest(
        @NotBlank @Size(max = 200) String title,
        @Size(max = 10_000) String description,
        @NotNull TaskPriority priority,
        LocalDate dueDate) {}
```

## 6. Testing Strategy (cross-cutting)

| Level | Scope | Tooling | Location / naming |
|---|---|---|---|
| Unit | Domain rules (status transitions, authorization decisions, mappers) | JUnit, AssertJ, Mockito; no Spring context | `src/test`, `*Test` |
| Web slice | Controllers: validation, status codes, ProblemDetail, security rules | `@WebMvcTest` + MockMvc, `spring-security-test` | `src/test`, `*Test` |
| Persistence slice | Repositories, queries, Flyway migrations against real Postgres | `@DataJpaTest` + Testcontainers Postgres 18 | `src/integrationTest`, `*IT` |
| Integration | Full HTTP flows through the app and the DB | `@SpringBootTest(webEnvironment=RANDOM_PORT)` + Testcontainers | `src/integrationTest`, `*IT` |
| gRPC | Service behavior and streaming; client ↔ server | In-process gRPC server/channel; Testcontainers for DB | `src/integrationTest`, `*IT` |
| Contract | Proto compatibility | `buf lint`, `buf breaking` against `main` in CI | CI step |
| Architecture | Feature packages don't reach into each other's internals; controllers don't touch repositories | ArchUnit | `src/test`, `ArchitectureTest` |
| Smoke | System runs end to end | Script against `docker compose` (S4) and the kind cluster after Flux reconciles (S5) | `scripts/smoke.sh` |

Rules:
- **Never use H2.** Every DB test runs against PostgreSQL through Testcontainers.
- Coverage gate: JaCoCo **≥ 80% line coverage** per service, excluding generated proto code and config classes. Falling below it fails `./gradlew build`.
- Every bug fix starts with a test that fails before the fix.
- Tests must be deterministic: inject a `Clock`, never call `Thread.sleep` in tests (use Awaitility for async), and use a fresh DB state for each test class.

## 7. Boundaries

**Always**
- Run `./gradlew build` before every commit. Commits are small, and each one maps to a session task.
- Add a **new** Flyway migration for every schema change.
- Validate all input at the edges (Bean Validation on REST, explicit checks on gRPC messages).
- Return `ProblemDetail` for REST errors and correct gRPC status codes for RPC errors.
- Update this spec first when a decision changes. Record significant decisions as ADRs in `docs/adr/`.
- Deliver every change through its own GitHub Issue, a feature branch named `<type>/<issue-number>-<short-description>`, where `<type>` is `feat`, `fix` or `chore` (e.g. `feat/123-short-description`), and a pull request, as described in `CLAUDE.md`. Pushing the issue's own feature branch is allowed.

**Ask first**
- Adding any dependency that isn't listed in §2.
- Changing a proto in a way `buf breaking` flags.
- Changing module boundaries, the capability map, or the authorization matrix.
- Changing CI permissions, secrets, or branch protection. Creating cluster-wide Kubernetes resources outside `deploy/`.
- Creating the GitHub repo, or pushing anything other than the current issue's feature branch.

**Never**
- Commit secrets or private keys. JWT keys and DB passwords are generated locally, git-ignored, or SOPS-encrypted.
- Edit a Flyway migration that has already been applied or merged.
- Use `ddl-auto=update` or `create` outside tests.
- Log passwords, tokens or full `Authorization` headers.
- Skip, disable, or delete failing tests to get to green. Never lower the coverage gate.
- Substitute H2 for PostgreSQL.
- Push directly to `main`, merge your own pull request, or rewrite Git history that has been pushed.

---

## Session 1 — `core-api`: Task & Project REST API, PostgreSQL + Flyway

**Objective:** bootstrap the repo from Spring Initializr and deliver working CRUD for projects and
tasks, persisted in PostgreSQL with schema managed by Flyway. This session has no authentication. Security comes in Session 2.

**Deliverables**
- A Gradle multi-project skeleton (`task-service` and an empty `proto`), the version catalog, Spotless, JaCoCo and ArchUnit.
- Migrations `V1__create_projects.sql` and `V2__create_tasks.sql`.
- REST endpoints, error handling, pagination and filtering.
- `compose.yaml` with Postgres for local development, used through Spring Boot's Docker Compose support.
- Actuator `health` with `liveness` and `readiness` groups on management port 8081.

**Data model (Session 1)**
- `projects(id uuid pk, key varchar(10) unique, name varchar(100), description text, next_task_number int, created_at, updated_at, version)`
- `tasks(id uuid pk, project_id fk→projects on delete cascade, number int, title varchar(200), description text, status, priority, due_date date, created_at, updated_at, version, unique(project_id, number))`
- `status ∈ {TODO, IN_PROGRESS, IN_REVIEW, DONE}` and `priority ∈ {LOW, MEDIUM, HIGH, URGENT}`, stored as varchar with CHECK constraints.
- Each task gets a readable key `<PROJECT_KEY>-<number>` (e.g. `TH-42`). The number comes from `projects.next_task_number`, incremented under a row lock.

**Endpoints**

| Method | Path | Notes |
|---|---|---|
| POST | `/api/v1/projects` | `201` + `Location`; `key` must be 2–10 uppercase letters and unique (`409` on duplicate) |
| GET | `/api/v1/projects` | paged: `page` (default 0), `size` (default 20, max 100; larger values are capped); fixed order, see below |
| GET / PATCH / DELETE | `/api/v1/projects/{id}` | PATCH carries `version` and changes `name` and/or `description` only; DELETE cascades tasks, `204` |
| POST | `/api/v1/projects/{projectId}/tasks` | `201`, status starts at `TODO` |
| GET | `/api/v1/projects/{projectId}/tasks` | filters `status`, `priority`, `dueBefore`; `page` (default 0), `size` (default 20, max 100), `sort` (`createdAt`, `dueDate`, `priority`) |
| GET / PATCH / DELETE | `/api/v1/tasks/{id}` | PATCH can change title, description, priority, dueDate, status |
| GET | `/api/v1/tasks/by-key/{key}` | e.g. `TH-42` |

Paged response shape: `{ "content": [...], "page": { "number", "size", "totalElements", "totalPages" } }`.

**Project rules** (decided in #3):
- The project `key` is immutable. PATCH ignores a `key` property in the body, and the stored key never changes.
- PATCH is a partial update. A missing or `null` field means "unchanged". An empty `description` (`""`) clears it: it is stored as `NULL` and returned as `null`. If sent, `name` must not be blank and must be at most 100 characters; `description` must be at most 10,000 characters.
- `version` is required in every PATCH and is checked first. A mismatch returns `409` even if no fields are sent. A PATCH that changes nothing leaves `version` and `updatedAt` unchanged. Two concurrent PATCH requests with the same `version` give one `200` and one `409`.
- The project list has a fixed order: `createdAt` ascending, then `id` ascending. A `sort` parameter is ignored.

**Status transitions:** forward one step at a time (`TODO→IN_PROGRESS→IN_REVIEW→DONE`), back any number of steps, or `DONE→TODO` to reopen. Any other change returns `409` with type `/problems/invalid-status-transition`.

**Acceptance criteria**
- [ ] Every endpoint above behaves as described, and an integration test covers each one.
- [ ] Invalid input returns `400` with a `ProblemDetail` that lists the field errors. Unknown IDs return `404`. Stale `version` returns `409`.
- [ ] Creating 50 tasks concurrently in one project yields numbers 1..50 with no gaps and no duplicates (integration test).
- [ ] Flyway runs on startup against an empty DB. Hibernate `validate` passes.
- [ ] `./gradlew build` passes with coverage ≥ 80%. ArchUnit rules pass.
- [ ] `docker compose up -d postgres && ./gradlew :task-service:bootRun` serves the API. `/actuator/health` returns `UP`.

---

## Session 2 — `identity`: JWT + Roles

**Objective:** require authentication for every API call and enforce global and per-project roles.

**Deliverables**
- Migrations `V3__create_users_and_memberships.sql` and `V4__add_task_assignee_reporter.sql`.
- Registration, login, JWT issuance (RS256), and a JWKS endpoint.
- Project membership endpoints and the authorization matrix below.
- Admin bootstrap from environment variables `TASKHUB_BOOTSTRAP_ADMIN_EMAIL` and `TASKHUB_BOOTSTRAP_ADMIN_PASSWORD`, used only if no ADMIN exists.

**Data model additions**
- `users(id uuid pk, email citext unique, password_hash, display_name, global_role ∈ {ADMIN, USER}, created_at, version)`
- `project_members(project_id fk, user_id fk, role ∈ {OWNER, MEMBER, VIEWER}, added_at, pk(project_id, user_id))`
- `tasks` gains `assignee_id` (nullable, fk users) and `reporter_id` (fk users). `reporter_id` is nullable at the DB level so tasks created before Session 2 survive, but the API always sets it.

**Endpoints**

| Method | Path | Auth |
|---|---|---|
| POST | `/api/v1/auth/register` | public; creates a USER, `201` |
| POST | `/api/v1/auth/login` | public; returns `{ accessToken, tokenType: "Bearer", expiresIn }` |
| GET | `/.well-known/jwks.json` | public; JWKS containing the public key |
| GET | `/api/v1/users/me` | authenticated |
| GET / POST | `/api/v1/projects/{id}/members` | POST body `{ userId, role }` |
| PATCH / DELETE | `/api/v1/projects/{id}/members/{userId}` | change role or remove a member |
| PATCH | `/api/v1/tasks/{id}` | now also takes `assigneeId`, which must be a member with role MEMBER or OWNER |

**Token:** RS256, 15-minute lifetime. Claims: `iss=taskhub`, `sub=<userId>`, `roles=[...]`, `iat`, `exp`, `jti`.
In dev the key pair is generated on startup. In every other environment it's loaded from a mounted secret. V1 has no refresh tokens (deferred).

**Authorization matrix**

| Action | ADMIN | OWNER | MEMBER | VIEWER | Non-member |
|---|---|---|---|---|---|
| Create project | ✓ | — (any USER may create; creator becomes OWNER) | | | ✓ |
| View project & tasks | ✓ | ✓ | ✓ | ✓ | `404` |
| Update / delete project | ✓ | ✓ | `403` | `403` | `404` |
| Manage members | ✓ | ✓ | `403` | `403` | `404` |
| Create / update / assign task | ✓ | ✓ | ✓ | `403` | `404` |
| Delete task | ✓ | ✓ | only if reporter | `403` | `404` |

Non-members get `404` rather than `403`, so they can't tell that a project exists. A project must
always have at least one OWNER: removing or demoting the last one returns `409`.

**Acceptance criteria**
- [ ] Every `/api/v1/**` endpoint except `auth/*` returns `401` without a valid token. Expired, tampered, or wrong-issuer tokens are rejected.
- [ ] Each cell of the authorization matrix has a test (parameterized web-slice tests plus one integration test per role).
- [ ] Passwords are stored as `{bcrypt}` hashes. Login failure returns a generic `401` and doesn't reveal whether the email exists.
- [ ] Tokens and passwords never show up in logs (a test captures the log output and asserts this).
- [ ] Assigning a task to a non-member returns `422`.
- [ ] Session 1's acceptance tests still pass, now running with authentication.

---

## Session 3 — `notifications`: gRPC notification-service with streaming

**Objective:** a separate `notification-service` that receives task events from `task-service` and
pushes them to connected users over a server-streaming gRPC call. Users can resume after a disconnect.

**Deliverables**
- The `proto` module with `taskhub/notification/v1/notification.proto`, plus a `buf.yaml` with lint and breaking-change rules.
- `notification-service`: Spring Boot 4.1 with Spring gRPC on port 9090, its own database `notifications`, and Flyway.
- The `task-service` `notify` package publishes events **after the transaction commits** (`@TransactionalEventListener(AFTER_COMMIT)`), asynchronously, with a bounded retry of 3 attempts and exponential backoff.

**Contract (sketch)**
```proto
syntax = "proto3";
package taskhub.notification.v1;

service NotificationService {
  rpc Publish(PublishRequest) returns (PublishResponse);                  // task-service → notification-service
  rpc Subscribe(SubscribeRequest) returns (stream Notification);          // user client, server streaming
  rpc MarkRead(MarkReadRequest) returns (MarkReadResponse);
}

message PublishRequest  { string event_id = 1; EventType type = 2; string task_id = 3; string task_key = 4;
                          string project_id = 5; string actor_id = 6; repeated string recipient_ids = 7;
                          string summary = 8; google.protobuf.Timestamp occurred_at = 9; }
message SubscribeRequest { optional int64 resume_after_id = 1; }
message Notification    { int64 id = 1; EventType type = 2; string task_id = 3; string task_key = 4;
                          string summary = 5; google.protobuf.Timestamp created_at = 6; }
enum EventType { EVENT_TYPE_UNSPECIFIED = 0; TASK_CREATED = 1; TASK_ASSIGNED = 2;
                 TASK_STATUS_CHANGED = 3; TASK_UPDATED = 4; TASK_DELETED = 5; }
```

**Rules**
- **Recipients** are the task's assignee, its reporter, and the project's OWNERs. `task-service` works out the list. The actor never gets their own event.
- **Auth:** each call sends `authorization: Bearer <jwt>` in gRPC metadata. `notification-service` validates it against `task-service`'s JWKS. `Subscribe` and `MarkRead` take the user from `sub`. `Publish` requires a service token with scope `notifications:publish`, which `task-service` issues to itself. Calls without a valid token fail with `UNAUTHENTICATED`, and calls without the right scope fail with `PERMISSION_DENIED`.
- **Persistence and replay:** every notification is stored, one row per recipient, before it's pushed. A `resume_after_id` on Subscribe first replays the stored rows in ascending id order, then switches to live delivery. `event_id` is unique per recipient, so a retried Publish doesn't create duplicates.
- **Backpressure:** each subscriber has a bounded buffer of 256 notifications. On overflow the stream ends with `RESOURCE_EXHAUSTED`, and the client resumes with its last id. Keepalive pings are configured. A user may hold several streams at once, for example on several devices.
- **Failure isolation:** if `notification-service` is down, task API calls still succeed. Failed publishes are logged and counted (`taskhub.notifications.publish.failures`). V1 accepts at-most-once delivery when all retries fail. A transactional outbox is deferred.

**Acceptance criteria**
- [ ] User B is subscribed. User A assigns a task to B. B receives `TASK_ASSIGNED` within 1 s (integration test with Awaitility). A doesn't receive it.
- [ ] B disconnects, three events happen, and B resubscribes with `resume_after_id`. B receives exactly those three in order, then live events.
- [ ] Sending the same `event_id` twice stores and delivers it once.
- [ ] With `notification-service` stopped, `PATCH /api/v1/tasks/{id}` still returns `200` and the failure counter goes up.
- [ ] A slow consumer overflowing its buffer gets `RESOURCE_EXHAUSTED`. Other subscribers aren't affected.
- [ ] `buf lint` passes. A manual `grpcurl` Subscribe works against a locally running service.

---

## Session 4 — `delivery`: Docker + GitHub Actions

**Objective:** reproducible images for both services, one command to run everything locally, and CI
that gates every change and publishes images.

**Deliverables**
- `task-service/Dockerfile` and `notification-service/Dockerfile`. Each is multi-stage: a JDK 25 build stage extracts Boot's layered jar (`java -Djarmode=tools extract --layers`), and the runtime stage is `eclipse-temurin:25-jre`, runs as a non-root user, uses `HEALTHCHECK`, and sets JVM memory with `-XX:MaxRAMPercentage=75`.
- `compose.yaml`: `postgres:18` (an init script creates the `tasks` and `notifications` databases and their users), `task-service`, and `notification-service`, with health-gated `depends_on`. Secrets come from a git-ignored `.env`, and `.env.example` is committed.
- `scripts/smoke.sh`: register → login → create project → create task → assign → confirm the notification arrives through `grpcurl`.
- `.github/workflows/ci.yml` runs on every PR and every push to `main`:
  `actions/setup-java` (temurin 25) → `gradle/actions/setup-gradle` (cache) → `./gradlew build` → `buf lint` and `buf breaking` → upload test and JaCoCo reports → build both images → Trivy scan (fails on CRITICAL).
- `.github/workflows/release.yml` runs on pushes to `main` and on `v*` tags. It pushes `ghcr.io/<owner>/taskhub-{task,notification}-service` tagged with the commit SHA, `main-<run>-<sha>` (sortable, used by Flux image automation in Session 5), and the semver tag when there is one. It uses `GITHUB_TOKEN` with minimal `permissions:`.
- `.github/dependabot.yml` covers Gradle, GitHub Actions and Docker.

**Acceptance criteria**
- [ ] `docker compose up --build` brings all services to healthy from a clean checkout, and `scripts/smoke.sh` passes.
- [ ] Images run as a non-root user and are each under 300 MB.
- [ ] A PR with a failing test, unformatted code, coverage below the gate, or a breaking proto change fails CI.
- [ ] A merge to `main` publishes both images to GHCR with the tags described above.
- [ ] No secrets in the repo. CI only uses `GITHUB_TOKEN`.

---

## Session 5 — `platform`: Kubernetes + Flux + Observability

**Objective:** run TaskHub on Kubernetes, managed declaratively by Flux, with enough telemetry to
diagnose problems without logging into a pod.

**Deliverables: Kubernetes**
- A `deploy/kind/cluster.yaml` cluster with an ingress controller.
- `deploy/apps/base/*`: Deployment (2 replicas, resource requests and limits, `readOnlyRootFilesystem`, non-root, liveness and readiness probes on `/actuator/health/{liveness,readiness}`, graceful shutdown), Service, ConfigMap, PodDisruptionBudget. `task-service` gets an Ingress. Each service has a ServiceAccount.
- `deploy/apps/overlays/dev`: image tags, replicas, env.
- PostgreSQL through **CloudNativePG** (a `Cluster` resource with one instance in dev), with databases for both services.
- Secrets (JWT key pair, DB credentials, admin bootstrap) encrypted with **SOPS + age**. Flux decrypts them in the cluster.

**Deliverables: Flux**
- `flux bootstrap github` pointing at `deploy/clusters/dev`.
- Kustomizations chained with `dependsOn`: `infrastructure` → `monitoring` → `apps`.
- HelmReleases for CloudNativePG, kube-prometheus-stack, Tempo, Loki and Alloy.
- Image automation: an `ImageRepository` and an `ImagePolicy` that picks the newest `main-<run>-<sha>` tag, and an `ImageUpdateAutomation` that commits tag bumps to `main`.

**Deliverables: Observability**
- **Metrics:** Micrometer Prometheus registry and a `ServiceMonitor` for each service. Custom metrics: `taskhub.tasks.created`, `taskhub.tasks.status.changed{from,to}`, `taskhub.notifications.active_streams` (gauge), `taskhub.notifications.delivered`, `taskhub.notifications.publish.failures`.
- **Traces:** OpenTelemetry via Micrometer Tracing, exported over OTLP to Alloy and then Tempo. Context carries through REST → `task-service` → gRPC → `notification-service`, so one trace covers an assignment end to end.
- **Logs:** Spring Boot structured JSON logging to stdout with `traceId` and `spanId`. Alloy ships the logs to Loki, and Grafana links from a log line to its trace.
- **Dashboards** are provisioned as code (ConfigMaps): RED metrics per service, JVM and virtual threads, DB pool, gRPC streams.
- **Alerts** are PrometheusRules: 5xx rate > 5% for 5 min; REST p99 > 1 s for 10 min; a service with no ready pods for 2 min; publish failures > 0 for 10 min.

**Acceptance criteria**
- [ ] On a fresh kind cluster, `flux bootstrap` plus applying the age key brings every Kustomization and HelmRelease to `Ready=True` without any manual `kubectl apply`.
- [ ] `scripts/smoke.sh` passes against the ingress.
- [ ] Merging a change to `main` rolls out a new image through Flux image automation with no manual step.
- [ ] Killing one `task-service` pod while `smoke.sh` runs in a loop causes no failed requests (2 replicas, a PDB and graceful shutdown).
- [ ] Grafana shows request metrics for both services, one trace spanning both services for a task assignment, and logs correlated by `traceId`.
- [ ] Each alert rule has been triggered once on purpose and shows up in Alertmanager.

---

## Success Criteria (overall)

1. All five sessions' acceptance checkboxes are ticked, and each is verified by a test or a documented manual check.
2. `./gradlew build` is green in CI on `main`, with coverage ≥ 80% per service.
3. A newcomer can go from clone to a working local stack with `docker compose up --build` in under 10 minutes, and to a working kind cluster by following `README.md`.
4. Every architectural decision that differs from this spec has an ADR.

## Out of Scope (Deferred to V2+)

- Refresh tokens, logout and token revocation, account lockout, and login rate limiting. V1 keeps auth minimal with short-lived tokens.
- Transactional outbox or a message broker (Kafka) for guaranteed delivery. V1 accepts at-most-once delivery when all retries fail.
- Comments, attachments, labels, sprints, subtasks and full-text search. They're feature growth beyond the core model.
- A web or mobile frontend, and email, Slack or push channels. Clients use the API and gRPC only.
- Organizations, multi-tenancy and SSO/OIDC federation. Self-issued JWT was chosen for V1.
- A cloud or production cluster, HPA, progressive delivery (Flagger), and multi-environment overlays. V1 targets kind and dev only.
- Notification retention and cleanup jobs, and user notification preferences.

## Resolved Decisions (2026-12-06)

1. **Kubernetes target:** a local kind cluster.
2. **GitHub:** the user's own GitHub account owns the repo, the GHCR images and the Flux bootstrap. The exact username gets confirmed before Session 4.
3. **Spring gRPC on Boot 4.1:** confirm the matching version at the start of Session 3. If none fits, fall back to `grpc-java` with a small custom auto-configuration and record it in an ADR.
4. **Registration:** open self-registration.

## Open Questions

- None blocking. Before Session 4: the GitHub username and repo name.
