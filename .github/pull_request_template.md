<!-- Replace ISSUE_NUMBER with the actual GitHub issue number -->
Closes #ISSUE_NUMBER

## Implementation summary

<!-- What this PR delivers, in 2–5 bullets. -->

## Design decisions

<!-- Choices made and why, and the alternatives you considered. Link the SPEC.md sections or ADRs. -->

## Acceptance criteria evidence

<!-- Copy each acceptance criterion from the issue and name the test or command that proves it. -->

- [ ] Describe an acceptance criterion: `SomeTest#method` or command output

## Test results

<!-- Paste the end of `./gradlew build` and the output of the issue's verification commands. -->

```
./gradlew build
BUILD SUCCESSFUL in ...
```

## Checklist

- [ ] The branch is based on the latest `main` and named `<type>/<issue-number>-<short-description>`, where `<type>` is `feat`, `fix` or `chore` (e.g. `feat/123-short-description`)
- [ ] Behaviour changes: tests were written before the implementation, and none were skipped or weakened
- [ ] Documentation-only changes: testing is marked N/A, with an explanation
- [ ] `./gradlew build` passes locally
- [ ] Only changes in scope for the linked issue
- [ ] Any change to architecture, dependencies, security rules, API contracts, CI or coverage thresholds was approved beforehand
- [ ] SPEC.md and README.md are updated if a decision or behaviour changed
