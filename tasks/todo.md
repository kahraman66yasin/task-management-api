# TaskHub — Session 1 (`core-api`) Task List

Source: `SPEC.md` · Plan: `tasks/plan.md`
Every task also has to meet the standing bar: tests written first, `./gradlew build` green, formatted, no secrets, and SPEC.md updated if a decision changed.

---

## Task 1: Bootstrap the repo and build

**Description:** Generate `task-service` from start.spring.io with Java 25, the latest Boot 4.1.x and the dependencies listed in SPEC §3. Turn it into a root multi-project build: version catalog, foojay toolchain 25, Spotless with palantir-java-format, and an `integrationTest` suite. Add `compose.yaml` with `postgres:18`, `application.yaml` (virtual threads, `ddl-auto=validate`, `open-in-view=false`, management port 8081, liveness/readiness probes) and `.gitignore`. Run `git init`.

**Acceptance criteria:**
- [x] `./gradlew build` passes on a machine with only JDK 21 installed (the toolchain fetches 25).
- [x] `TaskServiceApplicationIT` starts the app against Testcontainers Postgres 18 and finds `/actuator/health/readiness` `UP`.
- [x] `docker compose up -d postgres && ./gradlew :task-service:bootRun` starts the app, and `curl localhost:8081/actuator/health` returns `UP`.

**Verification:** `./gradlew build`; `./gradlew integrationTest`; manual curl.
**Dependencies:** None
**Files:** `settings.gradle.kts`, `build.gradle.kts`, `gradle/libs.versions.toml`, `task-service/build.gradle.kts`, `task-service/src/main/resources/application.yaml`, `compose.yaml`, `.gitignore`, the application class and its IT
**Scope:** M (mostly scaffolding)

## Task 2: Create and get a project

**Description:** Add `V1__create_projects.sql` and the `project` feature package (entity with `@Version`, repository, service, controller, records), plus the `common` error handling that maps errors to `ProblemDetail`.

**Acceptance criteria:**
- [x] `POST /api/v1/projects` returns `201` with a `Location` header. An invalid body returns `400` with field errors. A duplicate `key` returns `409`.
- [x] `GET /api/v1/projects/{id}` returns `200`, or `404` as a `ProblemDetail`.
- [x] `key` is validated as 2–10 uppercase letters.

**Verification:** web-slice `ProjectControllerTest`, `ProjectApiIT`; `./gradlew build`
**Dependencies:** T1
**Files:** `db/migration/V1__create_projects.sql`, `project/*`, `common/ApiExceptionHandler.java`, tests
**Scope:** M

## Task 3: List, update and delete projects

**Description:** Paged `GET /api/v1/projects` in the `PagedModel` shape, `PATCH` with optimistic locking, and `DELETE`.

**Acceptance criteria:**
- [x] The list respects `page`/`size`, defaults to size 20 and caps it at 100, and returns `{content, page{number,size,totalElements,totalPages}}`.
- [x] PATCH with a stale `version` returns `409`. PATCH applies only the fields that are present.
- [x] DELETE returns `204`, and a later GET returns `404`.

Delivered through issue #3, which holds the detailed acceptance criteria (fixed list order, immutable key, PATCH null rules, concurrent updates).

**Verification:** `ProjectApiIT`, `ProjectConcurrencyIT`; `./gradlew build`
**Dependencies:** T2
**Files:** `project/*`, `common/ApiExceptionHandler.java`, `application.yaml` (paging settings; no `WebConfig.java` needed), tests
**Scope:** S–M

### Checkpoint A: Projects complete
- [ ] `./gradlew build` green
- [ ] Project CRUD exercised manually with curl against compose Postgres
- [ ] Human review before starting on tasks

## Task 4: Create and get a task, with numbering

**Description:** Add `V2__create_tasks.sql` (fk cascade, CHECK constraints, unique `(project_id, number)`) and the `task` feature. Creating a task locks the project row and assigns `KEY-n`. Endpoints: `POST /projects/{projectId}/tasks`, `GET /tasks/{id}`, `GET /tasks/by-key/{key}`.

**Acceptance criteria:**
- [ ] A new task starts in `TODO`, and its response includes `key` (e.g. `TH-1`).
- [ ] 50 concurrent creates produce numbers 1..50 exactly (IT).
- [ ] Creating a task in an unknown project returns `404`, and an unknown task key returns `404`.

**Verification:** `TaskApiIT`, `TaskNumberingConcurrencyIT`; `./gradlew build`
**Dependencies:** T3
**Files:** `db/migration/V2__create_tasks.sql`, `task/*`, `project/ProjectRepository.java` (lock query), tests
**Scope:** M

## Task 5: List tasks with filters, paging and sorting

**Description:** `GET /api/v1/projects/{projectId}/tasks` with `status`, `priority` and `dueBefore` filters, paging, and sorting restricted to `createdAt`, `dueDate` and `priority`.

**Acceptance criteria:**
- [ ] Each filter works alone and combined (IT with seeded data).
- [ ] Sorting on a field outside the allowlist returns `400`.
- [ ] Returns the same paged shape as the project list.

**Verification:** `TaskQueryIT`; `./gradlew build`
**Dependencies:** T4
**Files:** `task/TaskController.java`, `task/TaskSpecifications.java`, `task/TaskService.java`, tests
**Scope:** S–M

## Task 6: Update tasks, status transitions, delete

**Description:** Add a `TaskStatus` transition rule as a pure domain method, `PATCH /api/v1/tasks/{id}` (title, description, priority, dueDate, status, plus `version`), and `DELETE`.

**Acceptance criteria:**
- [ ] Unit tests cover the whole 4×4 transition table. An invalid transition returns `409` with type `/problems/invalid-status-transition`.
- [ ] A stale `version` returns `409`. DELETE returns `204`.
- [ ] Deleting a project removes its tasks (IT).

**Verification:** `TaskStatusTest`, `TaskApiIT`; `./gradlew build`
**Dependencies:** T4
**Files:** `task/TaskStatus.java`, `task/TaskService.java`, `task/TaskController.java`, `common/ApiExceptionHandler.java`, tests
**Scope:** M

### Checkpoint B: Core API complete
- [ ] `./gradlew build` green
- [ ] Manual walkthrough: create project → tasks → filter → move through statuses → delete
- [ ] Human review

## Task 7: Quality gates and README

**Description:** Add an ArchUnit `ArchitectureTest` (feature packages don't reach into each other's internals, controllers don't depend on repositories, nothing depends on `..web..` from domain code) and a JaCoCo verification rule of ≥ 80% line coverage that `check` depends on, excluding config and the application class. Write a `README.md` quick start.

**Acceptance criteria:**
- [ ] Breaking an ArchUnit rule on purpose fails `./gradlew test`. Revert afterwards.
- [ ] `./gradlew build` fails when coverage drops below 80%, and passes on the current code.
- [ ] The README covers prerequisites, compose, bootRun and how to run tests.

**Verification:** `./gradlew build`; the deliberate-failure checks above
**Dependencies:** T6
**Files:** `build.gradle.kts` (jacoco), `task-service/src/test/.../ArchitectureTest.java`, `README.md`
**Scope:** S

### Checkpoint C: Session 1 done
- [ ] Every Session 1 acceptance box in SPEC.md is ticked
- [ ] `./gradlew build` green from a clean clone
- [ ] Human approval → plan Session 2 (`identity`)
