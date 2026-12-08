# CLAUDE.md — working rules for this repository

These rules are mandatory for every change, human- or agent-made. They describe *how* work is
done; *what* is built is defined in `SPEC.md`.

## Sources of truth

- `SPEC.md` is the single source of truth for scope, architecture and technical decisions.
  If an issue or instruction conflicts with it, stop and ask. When an issue changes a decision,
  update SPEC.md in the same issue and PR, before the implementation changes that depend on it.
- `tasks/plan.md` and `tasks/todo.md` hold the current session plan. Each task there is delivered
  through its own GitHub Issue.
- SPEC.md §5 (code style), §6 (testing strategy) and §7 (boundaries) apply to every change.

## Issues

- Work only on the currently assigned GitHub Issue. Never implement anything outside it: no
  "while I'm here" refactors and no work from the next task. Record follow-ups as proposed new issues.
- Every task has its own issue (use `.github/ISSUE_TEMPLATE/task.md`) containing:
  - Description
  - Acceptance criteria
  - Verification commands
  - Dependencies
  - Expected files/modules

  If any of these is missing or unclear, ask before starting.
- Don't start an issue until the issues it depends on are merged.

## Branches

- Never work, commit or push directly on `main`.
- Create one branch per issue from the latest `main`, named
  `<type>/<issue-number>-<short-description>`, where `<type>` is `feat`, `fix` or `chore`:

  | Type | Use for | Example |
  |---|---|---|
  | `feat` | New behaviour | `feat/123-short-description` |
  | `fix` | Bug fixes | `fix/123-short-description` |
  | `chore` | Build, docs, tooling, workflow | `chore/123-short-description` |

  ```bash
  git fetch origin
  git switch --no-track -c feat/123-short-description origin/main
  ```

- One issue per branch, one branch per pull request.

## Development: test-driven

- For behaviour changes, write or update a test first and watch it fail. Then implement until it
  passes, then refactor (red → green → refactor).
- For documentation-only changes, no new tests are needed. Mark testing as N/A in the PR and say
  why. `./gradlew build` must still pass.
- Every bug fix starts with a test that reproduces the bug.
- Put tests at the levels SPEC.md §6 defines: `*Test` in `src/test` and `*IT` in `src/integrationTest`.
  `*IT` tests run against PostgreSQL in Testcontainers, never H2.
- Never skip, disable or delete failing tests, and never weaken assertions to get to green.

## Verification before opening a PR

- Run `./gradlew spotlessApply`, then `./gradlew build`, which must pass. On Windows use
  `.\gradlew.bat spotlessApply` and `.\gradlew.bat build`. The build compiles with `-Werror` and runs `spotlessCheck`, the unit and slice
  tests and the integration tests. Docker must be running.
- Run every verification command listed in the issue.

## Pull requests

- The PR description starts with `Closes #<issue-number>` (e.g. `Closes #123`) and follows
  `.github/pull_request_template.md`:
  - Implementation summary
  - Design decisions
  - Acceptance criteria evidence: each criterion and the test or command that proves it
  - Test results
- Never merge your own PR. The human reviewer makes the final merge decision.
- Never push to `main`. Pushing the issue's own feature branch is allowed (SPEC.md §7).
- Don't force-push a branch that's under review without asking.

## Ask first

Stop and get explicit approval before changing:

- Architecture, module boundaries or package structure
- Dependencies or plugins: the Gradle build files and `gradle/libs.versions.toml`
- Security rules: authentication, authorization and secret handling
- API contracts: endpoints, request and response shapes, status codes and proto files
- CI workflows in `.github/workflows/`
- Coverage thresholds or other quality gates. These may only be raised, never lowered.

## Never

- Rewrite Git history that has been pushed: no rebase, amend or force-push of shared commits, and
  no `git reset` on `main`.
- Change tasks that are already merged, or Flyway migrations that have already been applied. A
  change goes in a new issue, and a schema change goes in a new migration.
- Commit secrets such as `.env` files or keys (SPEC.md §7).
