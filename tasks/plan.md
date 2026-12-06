# Implementation Plan: TaskHub — Session 1 (`core-api`)

Source spec: `SPEC.md` (§0–§7 and "Session 1 — core-api")
Task list: `tasks/todo.md`

## Overview
Create the repo with Spring Initializr, turn it into a Gradle multi-project build, and deliver
Project and Task CRUD over REST. Data lives in PostgreSQL 18 and Flyway manages the schema. There is
no authentication yet; that comes in Session 2. The session is done when every Session 1 acceptance
criterion in SPEC.md is checked off and `./gradlew build` is green.

## Architecture Decisions
- **Java 25 through a Gradle toolchain.** Only JDK 21 is installed locally. Gradle itself runs on 21,
  and the `org.gradle.toolchains.foojay-resolver-convention` plugin downloads Temurin 25 to compile
  and run the app. This avoids a manual JDK install, and CI uses the same mechanism.
- **Generate one project with Initializr, then restructure.** The output of start.spring.io becomes
  `task-service/`. Its wrapper and settings move up to the repo root. `proto/` is added later, in
  Session 3, so it doesn't sit empty until then.
- **Two migrations: `V1__create_projects` and `V2__create_tasks`.** Each feature arrives as a
  complete slice (schema, API and tests together). SPEC.md is updated to match.
- **Separate `integrationTest` source set** using Gradle's `jvm-test-suite` plugin. `./gradlew test`
  stays fast, and `check` depends on both suites.
- **Task numbering:** lock the project row (`PESSIMISTIC_WRITE` on `projects`), increment
  `next_task_number`, then insert the task, all in one transaction. It's simple and correct, and
  team-sized write volumes make it fast enough.
- **Pagination:** Spring Data `PagedModel` (`@EnableSpringDataWebSupport(pageSerializationMode = VIA_DTO)`)
  gives exactly the `{content, page{...}}` shape the spec asks for.
- **Optimistic locking:** JPA `@Version`. Every PATCH must send `version`, and a mismatch returns
  `409 /problems/conflict`.
- **One `@RestControllerAdvice`** in `common` turns validation errors, not-found, conflict and
  invalid-transition errors into `ProblemDetail`, each with its own stable `type` URI.

## Dependency Graph
```
T1 bootstrap (build, compose, health, Testcontainers harness)
 └─ T2 project create/get (+ error handling)
     └─ T3 project list/update/delete
         └─ T4 task create/get (+ numbering)
             ├─ T5 task list (filters, paging, sort)
             └─ T6 task update/status transitions/delete
                 └─ T7 quality gates (ArchUnit, JaCoCo 80%) + README
```
The order is strictly sequential, because each slice builds on the schema and conventions of the one
before it.

## Task List
See `tasks/todo.md`, in this order: T1 → T2 → T3 → **Checkpoint A** → T4 → T5 → T6 → **Checkpoint B** → T7 → **Checkpoint C**.

## Risks and Mitigations
| Risk | Impact | Mitigation |
|---|---|---|
| Docker daemon not running (it didn't respond during the environment check) | High: no Testcontainers and no compose | Start Docker Desktop before T1. T1 verifies it with a context-load test |
| Spring Boot 4.1.x or Java 25 not offered by start.spring.io | Med | Query start.spring.io metadata first and use the newest 4.1.x. If it isn't there, stop and ask |
| Foojay toolchain download blocked (proxy or offline) | Med | Fallback: install Temurin 25 manually and point `org.gradle.java.installations.paths` at it |
| Testcontainers on Windows Docker Desktop | Low | Use the default npipe strategy. Fall back to `DOCKER_HOST` if it fails |
| Concurrent task-numbering deadlocks | Low | Use one consistent lock order (project row first). A concurrency test of 50 parallel creates in T4 checks it |

## Open Questions
- None blocking Session 1. The GitHub username is needed before Session 4 (`gh` CLI isn't installed, so I couldn't detect it).
