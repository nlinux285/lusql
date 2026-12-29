# LOG.md

Append-only history of what was actually done. Old entries are never edited or deleted.
Format: CLAUDE.md section 11, plus the agent/model field the spec asks for.
Until the harness exists (Phase 1), all work is done by hand by Claude Code (Sonnet 5.5) playing the agent roles. This is stated honestly in PLAN.md section 5.

### 2026-12-29 | SETUP | Claude Code (Sonnet 5.5), by hand
- Action: Plan approved by the human. Answers recorded: Q1 `claude -p` (tested: reply `pong`, exit code 0), Q2 dependency downloads allowed, Q3 Java SDK allowed if simplest, Q4 Track A, Q5 Java, Q6 tiers = Opus 5.5 / Sonnet 5.5 / Haiku 5.5, Q7 deadline 2027-01-25, Q9 public repo `https://github.com/nlinux285/lusql.git`, Q10 installs allowed. Installed with winget: Java 21.0.13 (Temurin), Git 2.56.1. Gradle is not on winget: downloaded 9.9.4 from services.gradle.org, SHA-256 checksum verified, used once in a temporary folder to create the wrapper.
- Files changed: `PLAN.md` (status, Q1-Q10 answers, schedule note), `.gitignore`
- Test run: `java -version` -> 21.0.13; `git --version` -> 2.56.1; `claude -p "Reply with exactly one word: pong"` -> `pong`
- Attempts: 1
- Decisions or deviations: Git author is `nlinux285 <nlinux285@users.noreply.github.com>` (local to this repo) so no personal email appears in public history. First commit made locally; the push needs the human's GitHub sign-in and is pending.

### 2026-12-29 | P0.S1.T1 | Claude Code (Sonnet 5.5), by hand
- Action: Created `settings.gradle`, `build.gradle` (Java 21 toolchain, JUnit 5.14.5 via `junit-bom`, `junit-jupiter`, `junit-platform-launcher`) and the Gradle wrapper 9.9.4.
- Files changed: `settings.gradle`, `build.gradle`, `gradlew`, `gradlew.bat`, `gradle/wrapper/*`
- Test run: `.\gradlew.bat build` -> BUILD SUCCESSFUL
- Attempts: 1
- Decisions or deviations: Added compiler flag `-Xpkginfo:always` so each package leaves a `package-info.class` the smoke test can load.

### 2026-12-29 | P0.S1.T2 | Claude Code (Sonnet 5.5), by hand
- Action: Created 10 empty packages under `com.algebra.lusql`, each with a `package-info.java`: catalog, storage, index, lexer, parser, analyzer, planner, executor, engine, cli.
- Files changed: `src/main/java/com/algebra/lusql/*/package-info.java`
- Test run: `.\gradlew.bat build` -> BUILD SUCCESSFUL
- Attempts: 1
- Decisions or deviations: The `ui` package from the plan's structure was NOT created, because Track A was chosen (Q4). It is added only if Track B is ever requested. `storage/persist/` is created in Phase 10.

### 2026-12-29 | P0.S1.T3 | Claude Code (Sonnet 5.5), by hand
- Action: Added `SmokeTest` with one test method: `1 + 1 == 2` and "every package loads" (via `package-info`).
- Files changed: `src/test/java/com/algebra/lusql/SmokeTest.java`
- Test run: `.\gradlew.bat build` -> `SmokeTest > testRunnerWorksAndAllPackagesLoad() PASSED`. Negative check: with `cli/package-info.java` temporarily hidden the test FAILED, then the file was restored and the build was green again.
- Attempts: 1 (one wrong PowerShell rename command in the negative check, my own mistake, no files changed by it)
- Decisions or deviations: none

### 2026-12-29 | P0.S1.T4 | Claude Code (Sonnet 5.5), by hand
- Action: Created this `LOG.md` with the entries above.
- Files changed: `LOG.md`
- Test run: not applicable (documentation)
- Attempts: 1
- Decisions or deviations: none

### 2026-12-29 | P0.S1 (Stage) | Claude Code (Sonnet 5.5), by hand
- Action: Stage test run: `.\gradlew.bat build` -> BUILD SUCCESSFUL, 1 test passed (twice: before and after the negative check). No earlier tests exist yet, so there is no regression set. All four tasks marked done in `PLAN.md`. Stage stopped; waiting for the human's approval.
- Files changed: `PLAN.md` (task statuses)
- Test run: `.\gradlew.bat build` -> exit code 0
- Attempts: 1
- Decisions or deviations: see the notes on P0.S1.T2 (no `ui` package) and the pending push in SETUP.

### 2026-12-29 | SETUP (git) | Claude Code (Sonnet 5.5), by hand
- Action: At the human's request, `CLAUDE.md` was removed from git tracking (`git rm --cached`, the file stays on disk) and added to `.gitignore`, so it is never pushed again. P0.S1 was committed with conventional commits.
- Files changed: `.gitignore`, git index
- Test run: `git ls-tree -r origin/main` showed `CLAUDE.md` in the first pushed commit `c7bb79c`; `git check-ignore -v CLAUDE.md` confirms it is now ignored
- Attempts: 1
- Decisions or deviations: `CLAUDE.md` still exists in the git history of commit `c7bb79c` on GitHub. Removing it from history would need a history rewrite and a force-push; this was not done and needs the human's approval.
