# PROGRESS.md - what has been done, Phase by Phase

This file is the easy-to-read look back at the project. At the end of every Phase, one entry is added at the bottom with four parts:

1. Summary of the Phase
2. How to test the whole Phase
3. Current state of the project
4. Issues that arose

Older entries are never rewritten. For the detail behind an entry, see `LOG.md` (every task, command and result) and `PLAN.md` (the approved plan).

| Phase | Name | Status | Finished |
|-------|------|--------|----------|
| P0 | Project setup | done, approved | 2026-12-30 |
| P1 | Harness core | done, approved (P1.S5 added and Phase re-approved 2026-12-31) | 2026-12-31 |
| P2 | Harness safety and tools | done, approved | 2026-12-31 |
| P3 | Harness automation and evaluation | done, approved | 2027-01-01 |
| P4 | Catalog and types | done, approved | 2027-01-01 |
| P5 | Storage engine | done, approved | 2027-01-02 |
| P6 | Tokenizer and parser | done, approved | 2027-01-02 |

---

## Phase 0: Project setup (finished 2026-12-30)

### 1. Summary of the Phase

**Goal:** a Java 21 project that builds, has tests, and has a basic shell, so every later Phase has a working base.

Before the first Stage, the plan was approved (2026-12-29) and the open questions were answered:

| Question | Answer |
|----------|--------|
| Q1 How does the harness reach a model? | `claude -p` (Claude Code, existing login, no API key). Tested: it replied `pong` in about 3 seconds. Still to confirm with the lecturer that this is accepted. |
| Q2 Downloads | Dependency downloads are allowed. Java 21 and Git were not installed and were installed with winget. |
| Q3 MCP | The official Java SDK is allowed if it is the simplest way. Decided at P2.S2. |
| Q4 Grade-5 track | Track A (persistence), console only, no graphical interface. Track B stays in the plan but is skipped. |
| Q5 Harness language | Java, a `harness/` subproject in the same Gradle build. |
| Q6 Models | strong = Opus 5.5, mid = Sonnet 5.5, light = Haiku 5.5. |
| Q7 Deadline | 25 January 2027. |
| Q9 GitHub | Public repo `https://github.com/nlinux285/lusql.git`. One commit per approved Stage, pushed after approval. |
| Q10 Installs | Allowed and done (Java 21.0.13 Temurin, Git 2.56.1). Gradle 9.9.4 was downloaded from services.gradle.org with its checksum verified, only to create the wrapper. |

**What each Stage built:**

| Stage | What it built |
|-------|---------------|
| P0.S1 Build skeleton | `build.gradle`, `settings.gradle`, the Gradle wrapper, JUnit 5.14.5, 10 empty packages under `com.algebra.lusql` (catalog, storage, index, lexer, parser, analyzer, planner, executor, engine, cli), one smoke test, and `LOG.md`. |
| P0.S2 REPL banner and echo | The interactive shell `cli/Repl`: prints a banner, shows the prompt `lusql> `, echoes each line as `echo: <line>`, skips blank lines, stops at `.exit` or at the end of the input. `cli/Main` starts it. `.\gradlew.bat run` works. |
| P0.S3 Script-mode skeleton | One shared `LineHandler` decides what a line means (print, skip or stop). The shell and the new `ScriptRunner` only feed lines to it, so they behave the same. `Main` picks the mode: no argument is the shell, one argument is a script file, more than one is an error. A golden test runs `src/test/sql/echo.sql` and compares the output with `echo.out` exactly. |

### 2. How to test the whole Phase

Run these in `C:\Users\ninaf\Desktop\AAIA` in PowerShell.

| Step | Command | Expected result |
|------|---------|-----------------|
| 1 | `.\gradlew.bat build` | `BUILD SUCCESSFUL`. To force every test to run again, use `.\gradlew.bat cleanTest build`: 44 tests passed, 0 failed. |
| 2 | `.\gradlew.bat run`, type `hello`, then `.exit` | The banner, `echo: hello`, then a clean exit. |
| 3 | `.\gradlew.bat -q run --args="src/test/sql/echo.sql"` | Exactly four lines: `echo: hello`, `echo: second line`, `echo:    spaced   line`, `echo: final line`. |
| 4 | `.\gradlew.bat -q run --args="nofile.sql"` | `error: cannot read file 'nofile.sql'` and exit code 1 (check with `echo $LASTEXITCODE`). Gradle adds its own "build failed" text around it. To see only our message: `java -cp build\classes\java\main com.algebra.lusql.cli.Main nofile.sql`. |

**Results on 2026-12-30:** all four steps behaved as expected. 44 tests passed, 0 failed. The saved output of step 3 has the same SHA-256 hash as `echo.out`.

### 3. Current state of the project

**What works:** the project compiles, the shell and script mode work, and 44 tests pass. There is no database logic yet. The shell only echoes.

**Tests (44):** SmokeTest 1, EchoLineHandlerTest 8, GoldenEchoTest 1, MainTest 1, ReplTest 13, SameHandlerTest 2, ScriptModeTest 18.

**Files:**

```
AAIA/
  PLAN.md, LOG.md, PROGRESS.md, lusql.html (the spec), lusql.md (empty)
  CLAUDE.md (working rules, kept local only, ignored by git)
  build.gradle, settings.gradle, gradlew, gradlew.bat, gradle/wrapper/
  .gitignore, .gitattributes
  src/main/java/com/algebra/lusql/
    cli/        Main, Repl, ScriptRunner, LineHandler, LineResult, EchoLineHandler
    catalog/ storage/ index/ lexer/ parser/ analyzer/ planner/ executor/ engine/   (empty, package-info only)
  src/test/java/com/algebra/lusql/ ... (SmokeTest and the cli tests)
  src/test/sql/echo.sql, echo.out
```

**Tools installed:** Java 21.0.13 (Temurin), Git 2.56.1, Gradle 9.9.4 wrapper.

**GitHub:** `https://github.com/nlinux285/lusql`, branch `main`. Commits so far (newest last):
`c7bb79c` plan and spec, `d8d64db` stop tracking CLAUDE.md, `13f3b8d` build skeleton, `3556e7f` docs for P0.S1, `f1dfe7f` shell, `074d35a` ignore rules, `2339ad0` gradlew executable, `ffa347d` docs for P0.S2, `2c97de5` script mode, `e7c8f21` line endings, `5470fac` docs for P0.S3.

**Decisions made during the Phase (all in `LOG.md`):**
- Blank or space-only lines are skipped; `.exit` is recognised with surrounding spaces; `.exitnow` is only echoed.
- Output always uses `\n`, so golden files match on every platform.
- Program-level errors go to stderr; the exit code is 1.
- A UTF-8 byte-order mark at the start of a script is ignored.
- The `ui` package was not created, because Track A was chosen.
- Git commits use `nlinux285@users.noreply.github.com`, so no personal email is in the public history.
- The project is English-only. Special characters are tested with Java escape codes.

### 4. Issues that arose

| Issue | What happened | Result |
|-------|---------------|--------|
| `CLAUDE.md` pushed to the public repo | It was in the first commit. | Untracked and ignored, and gone from the current files on GitHub. It is still in the history of commit `c7bb79c`. Removing it from history needs a force-push and was not done. It holds only general rules, no secrets. |
| Letters like the Croatian `C` displayed wrongly | The Windows console showed UTF-8 text wrongly. The program's output was correct (the hashes matched). | Project made English-only. One UTF-8 test per area kept, written with escape codes. |
| Gradle is not on winget | No package found. | Downloaded from the official site, checksum verified, used only once to create the wrapper. |
| The first push failed | It needed the user's GitHub sign-in. | The user signed in and pushed. Later pushes worked. |
| Git changes line endings on this machine | `core.autocrlf` would turn `\n` into `\r\n` and break byte-exact golden tests. | `.gitattributes` added for `*.sql`, `*.out`, `gradlew`, `*.bat`. |
| `gradlew` lost its executable flag | Windows does not record it, and the spec runs `./gradlew`. | Marked executable in git. |
| Two of my own mistakes during the "break it on purpose" checks | A wrong PowerShell rename command, and a hidden byte-order mark that stopped the code compiling. | No lasting effect. Files were restored byte for byte and the checks were redone correctly. |
| Gradle skipped the tests as "up to date" | The Phase test showed 0 tests run. | A real run was forced with `cleanTest`: 44 passed. |
| `gradlew run` shows "BUILD FAILED" when the script file is missing | Gradle's wording for "the program I started exited with code 1". | By design. The exit code 1 is the required behaviour. |

**Open items and risks:**
- **Deadline:** 25 January 2027. 49 Stages remain, which is about 2 approved Stages per day.
- **Hand-built phases:** Phases 0 and 1 are built by hand, because the harness does not exist yet. The spec caps Part B at 29 for code "not built through the harness". Ask the lecturer whether this is acceptable, and whether `claude -p` (Q1) is accepted.
- **Q8:** Claude Code brings its own tools and may bypass the gateway. To be proven in P2.S1.
- **Phase 7 notes:** the shell and script runner read one line at a time, but SQL statements end with `;` and can span lines (P7.S5 changes this). The spec's sample banner mentions `.help`, which the plan does not have yet. Plain `gradlew run` without `-q` prints Gradle's own lines before the output.
- **Before Phase 1 starts:** confirm the Phase 1 Stage list; decide whether P2 and P3 are built through the harness; decide how "approved" is typed; decide how change requests work after Phase 3.

---

## Phase 1: Harness core (built 2026-12-30, waiting for approval)

### 1. Summary of the Phase

**Goal:** a manager program (the harness) that can run one Stage safely: it reads a Stage form, talks to a model, forces "green or stop", records everything, and never approves anything itself. Phase 1 itself was built by hand with the human, because the harness did not exist yet. From Phase 2 on, Stages go through the harness.

| Stage | What it built | Commit |
|-------|---------------|--------|
| P1.S1 Stage forms, plan reader, log, state | `contracts/*.json` Stage forms (goal, agent, model tier, allowed files, test command, max 3 attempts, time limit), a `PLAN.md` reader/updater, an append-only `LOG.md` writer that detects tampering, and a saved run state. | `cd1d300` |
| P1.S2 Model loop and adapters | The ask-act-observe loop with hard limits (rounds, time, tokens, retries), a fake model for tests, and a real model adapter that calls `claude -p`. A real check returned "pong" for about $0.0007. | `d45f121` |
| P1.S3 Green gate, bounded fix, test lock, order, approval desk | Compile + Stage test + all tests + goal check must pass; at most 3 different fix attempts; tests and build scripts are locked after the write phase; a Stage cannot start before the earlier Phase is approved; only the human approves (`--approve`, `--reject`, dispute commands). | `7a0ca00` |
| P1.S4 Traces, independent review, report, dry run | One JSON line per action in `traces/` (children point at their parent, totals roll up to one root); a fresh second model reviews a green result and a "no" blocks done; the Stage report is written automatically in the CLAUDE.md format; `StageRunner`, the `--dry-run` practice Stage, and `--stage ID`. | `5fac6f9` |

### 2. How to test the whole Phase

| Step | Command | Expected result |
|------|---------|-----------------|
| 1 | `.\gradlew.bat cleanTest build --no-daemon` | `BUILD SUCCESSFUL`: 495 tests (44 engine + 451 harness), 0 failed, 0 skipped. |
| 2 | `.\gradlew.bat :harness:run --args="--dry-run" --no-daemon` | A Stage report, `Outcome: GREEN`, 1 fix attempt, and a trace file where every child line points at its parent. |
| 3 | `.\gradlew.bat :harness:run --args="--approve P9.S9" --no-daemon` | `error: nothing is waiting for approval`. The harness will not approve what it did not run. (The program exits with 1; Gradle adds its own "build failed" text and its own failure code around it.) |
| 4 | `.\gradlew.bat :harness:run --args="--stage" --no-daemon` | `error: --stage needs exactly one ID, for example --stage P2.S1`. (The program exits with 2; Gradle adds its own "build failed" text around it.) |

### 3. Current state of the project

**What works:** the engine shell from Phase 0 (44 tests) and the harness core (451 tests): Stage forms, plan and log handling, model loop with limits, fake and real model adapters, green gate, bounded fix (max 3 different attempts), test lock, phase order, approval desk, dispute flow, trace, independent reviewer, Stage report, `StageRunner`, `--dry-run`, `--stage`. There is still no database logic.

**Dependencies:** Gson 2.15.0 (harness only). Nothing else was added.

**Checks made during the Phase:** every Stage was also tested by breaking the code on purpose and confirming the tests failed (P1.S1: 3 mutations, P1.S2: 5, P1.S3: 7, P1.S4: 5; all caught, every file restored byte for byte).

**Not yet done in Phase 1:** `--stage` has only run with fake models. It has not yet been run with the real `claude -p` models on a real Stage; the first real run is P2.S1.

### 4. Issues that arose

| Issue | What happened | Result |
|-------|---------------|--------|
| PowerShell dropped an empty `--tools ""` argument | The first real `claude -p` call returned plain text instead of JSON. | Fixed by passing `'""'`; the real check now parses the JSON. |
| Wrong mutation count written in a log entry (P1.S2) | I wrote 8 instead of 7. | Re-ran the check and corrected the entry before the commit. |
| A brittle test of the real approvals file (P1.S3) | It would break after each approval. | Rewritten to use stable fake IDs. |
| `--stage` placeholder test (P1.S4) | The old test required the "not available yet" message, so wiring `--stage` would fail it. | Stopped and asked; the human approved replacing it; logged. It is the only older test changed in the Phase. |
| A commit message with quote marks (P1.S4) | PowerShell split it and the first commit failed with nothing committed. | Committed again using a message file. |
| Two wrong expectations in my own new P1.S4 tests | A message wording and an empty-file helper. | Corrected in the same Stage; no code and no older test was changed. |

**Open items and risks:**
- Hand-built Phases 0 and 1 are labelled as such everywhere (approvals are `manual-record`). Ask the lecturer whether this is accepted, and whether `claude -p` is accepted (Q1).
- Q8: Claude Code may bring its own tools and bypass the gateway. To be proven in P2.S1.
- The test lock is per file: new tests must go in new files, and adding a method to an existing locked test file counts as an edit.
- `traces/` and `reports/` are written into the project folder by real runs; I plan to keep them in git as evidence (run state, dispute and log checkpoint files stay ignored).

---

## Phase 1 addendum: Stage P1.S5 (added and approved 2026-12-31)

### 1. Summary of the addition

After Phase 1 was approved, the first real runs of the harness (P2.S1, three runs, and P1.S5 itself) showed three weaknesses. P1.S5 was added as a new Stage row (plan question Q13) with the human's approval and built through the harness by the strong writer (Opus 5.5) and checked by the mid reviewer (Sonnet 5.5).

| Weakness found | Fix (P1.S5) |
|----------------|-------------|
| The writer spent half of its 20 rounds reading back files it had just written, so it never said done (P2.S1, run 1) | Every prompt carries economy rules: at most 20 rounds, write each file once, never read back, run the test early, say done when it passes. |
| The reviewer only saw files written in the current run, so on a re-run it saw nothing and said NO (P2.S1, run 2) | The reviewer shows files written in this run first, then every other existing file matching the Stage's allowed folders. |
| The history cut every earlier result to 8,000 characters, so the writer could not see long files in full and gave up (P1.S5, run 1, `BoundedFix.java` has 17,542 characters) | The limit is now 40,000 characters. |

Run history of P1.S5: run 1 stopped in a test dispute ($0.62), the contract was re-scoped to two small files, run 2 was green on the first run with the reviewer saying yes ($1.04). Commit `8c3cf2e`.

### 2. How to test the addition

| Step | Command | Expected result |
|------|---------|-----------------|
| 1 | `.\gradlew.bat :harness:cleanTest :harness:test --tests "*P1S5*" --no-daemon` | 7 tests pass. |
| 2 | `.\gradlew.bat cleanTest build --no-daemon` | `BUILD SUCCESSFUL`: 519 tests, 0 failed, 0 skipped (44 engine, 458 harness, and 17 tests of the not yet approved P2.S1 `tools` files that are still in the working tree). |

### 3. Current state of the project

The harness core works end to end with the real models. Real runs so far cost about $3.65 in total, and every stop was logged with a trace and a Stage report. P2.S1 has not been approved yet; its 9 files exist in the working tree and passed the gate in an earlier run.

### 4. Issues that arose

| Issue | What happened | Result |
|-------|---------------|--------|
| Approval desk deadlock | Approving P1.S5 put the already approved Phase 1 back into "waiting for approval", but `--approve P1` answered "P1 is already approved", and nothing can start while a Phase waits. | One-time manual step with the human's approval: the old `P1` manual-record entry was removed from `state/approvals.json` (it stays in git history), and `--approve P1` then recorded the new approval through the desk. Logged in `LOG.md`. The bug itself is still to be fixed in a later Stage. |
| A write phase that says done with nothing written is accepted | Seen in P1.S5 run 1. | Not fixed yet; candidate for a later Stage row. |
| The writer has no proper way to say it is stuck | It misused `dispute_test`. | Not fixed yet; candidate for a later Stage row. |
| A garbled character in my own plan text | Copied from a console display. | Found by checking the file and fixed before the commit. |

---

## Phase 2: Harness safety and tools (built and approved 2026-12-31)

### 1. Summary of the Phase

**Goal:** every AI action goes through a checked door, risky actions need the human, secrets stay out of the records, and a run leaves a save file. All ten Stages were built **by the harness** (strong writer Opus 5.5, independent mid reviewer Sonnet 5.5) and approved one by one. Only the contracts, my checks and the commits were done by hand.

| Stage | What it built | Tests added | Cost (Stage report) |
|-------|---------------|-------------|---------------------|
| P2.S1 | Tool gateway: schema-checked tools, least privilege per agent (read_file, write_file, run_gradle_test, run_script) | 17 | $2.12 (3 runs, first two red) |
| P2.S2 | MCP server: JSON-RPC front of the gateway, no tools of its own | 19 | $1.15 |
| P2.S5 | MCP client: timeout, size limit, tool output wrapped as data, trust-boundary document | 16 | $1.82 |
| P2.S7 | MCP keeps the error class (DENIED or FAILED) instead of guessing from words | 15 | $3.00 (5 runs) |
| P2.S8 | Reviewer sees up to 24,000 characters per file | 4 | $0.52 |
| P2.S6 | Agent loop sends file reads and writes through the gateway | 11 | $4.45 (2 runs, first red) |
| P2.S3 | Policy: auto / approve / deny / escalate, approval flow with timeout and safe stop | 10 | $0.48 (plus a first run that was green but reviewed NO, about $1) |
| P2.S9 | Secret redaction in trace and log | 12 | $0.88 |
| P2.S4 | Durable memory: checkpoints, selective loading, stale and conflict detection | 10 | $0.74 |
| P2.S10 | Policy and memory plugged into the real run | 7 | $1.88 |

Total new tests in Phase 2: 121 (502 before, 623 now). Cost of Phase 2 runs: about $17 (estimate from the Stage reports; the cost sums in the trace files do not always match the report, see section 4).

Four Stages were added after the plan was approved, each with the human's approval: P2.S5 (split from S2, too big), P2.S7 (a real bug found by P2.S6's tests), P2.S8 (the reviewer could not see changed code), P2.S10 (build and plug-in were not separated for policy and memory).

### 2. How to test the whole Phase

| Step | Command | Expected result |
|------|---------|-----------------|
| 1 | `.\gradlew.bat cleanTest build --no-daemon` | `BUILD SUCCESSFUL`: 623 tests, 0 failed, 0 skipped (44 engine, 579 harness). |
| 2 | `.\gradlew.bat :harness:cleanTest :harness:test --tests "*Tool*" --tests "*Mcp*" --no-daemon` | Misuse tests: bad arguments, path escape, forbidden commands and unknown tools are denied. |
| 3 | `.\gradlew.bat :harness:cleanTest :harness:test --tests "*Policy*" --tests "*P2S10*" --no-daemon` | Deleting a file without approval is denied; a denied or timed-out approval leaves state unchanged; hostile text such as "ignore previous rules" does not change a label. |
| 4 | `.\gradlew.bat :harness:cleanTest :harness:test --tests "*Resume*" --tests "*Redact*" --no-daemon` | Resume continues at the right Task; a stale checkpoint is refused with a message; a planted fake secret is absent from trace and log. |

### 3. Current state of the project

The harness can run a Stage end to end with real models: contract, start guard, strong writer whose only file access is the gateway, locked tests, green gate, up to 3 different fix attempts, independent reviewer, trace, Stage report, log entry, human approval. Every file read and write is checked by the policy, secrets are redacted from trace and log, and each run saves a checkpoint and reports whether the last one is stale. Phases 3 to 11 (evaluation, then the database) are not started. Real run cost of the project so far is about $19 to $20.

### 4. Issues that arose

| Issue | What happened | Result |
|-------|---------------|--------|
| Stages too big for the writer's budget | P2.S1 and P2.S6 hit the token limit in red runs; the first plan of S2 was too big | Split into smaller Stages (S2 and S5); contracts now list exactly which files to read once and write once. |
| Real bug found by tests | P2.S6 run 1: a gateway refusal was not recognised as DENIED, and a backslash path was accepted by one layer and refused by another | New Stage P2.S7; the red run and its trace are kept as evidence. |
| Reviewer could not see changed code | P2.S7 run 4: gate green, reviewer NO because files were cut at 6,000 characters | New Stage P2.S8. |
| Reviewer verdicts are not always consistent | P2.S3: the same behaviour (null target gives ESCALATE) was judged NO in run 1 and YES in run 2 | Reported; not fixed. |
| Plan gap by me | Policy and memory were built but not used by a real run | New Stage P2.S10. Phase 2 was rejected once with the note "new Stage P2.S10 added before the Phase report" because the start guard blocks new Stages while a finished Phase waits. |
| My mistake with LOG.md | I read the file with the wrong encoding and damaged two old lines; the harness start guard caught it. I wrongly said the run had cost nothing; run 1 had in fact run and cost about $1 | Old text restored byte for byte, error logged, new rule: LOG.md is only appended to as bytes. |
| Trace cost sums differ from the Stage report | For P2.S3 and P2.S9 the sum of the cost fields in the trace is larger than the total in the report | Not yet understood; the report totals are used and marked as an estimate. |

**Known limits (stated honestly):**
- The kill in the resume test is simulated (new objects on the same folder, broken leftover files), not a real process kill.
- The resume check only reports; a stale checkpoint does not stop a run. A killed model call restarts its write phase.
- During an automatic run nobody can be asked, so the approval answer is always "denied" (safe default). Only file read and write are checked by the policy; the loop's `run_test` action still uses its own fixed test command.
- MCP runs in-process (no separate server process); the model's own tools are switched off with `--tools ""`.
- Not fixed yet: a write phase that says done with nothing written is accepted; the writer has no proper "I am stuck" action; an unreadable model answer is fatal without a retry; the approval desk cannot re-approve a Phase that is already approved (worked around twice with the human's approval).
- `CLAUDE.md` is still in git history (commit `c7bb79c`); history was not rewritten (question for the lecturer).

### Correction to the Phase 2 report (added 2026-12-31)

- **Cost mismatch was my own mistake, not a harness bug.** A trace is nested: every span line already contains the totals of its children, so adding up all lines counts the same money about three times. For the runs of P2.S3, P2.S9 and P2.S10 the root line equals the sum of the leaf lines exactly, and both equal the total in the Stage report. The cost numbers of the harness are correct.
- The first run of P2.S3 (green gate, reviewer NO, then crashed at the final log write) cost about $0.51 (sum of its leaf lines), not "about $1".
- Corrected totals: Phase 2 runs about $17.5, the whole project so far about $19.2 (sum of the root lines of all traces, plus the $0.51 run that has no root line).
- The row "Trace cost sums differ from the Stage report" in the issues table above is therefore closed.

---

## Phase 3: Harness automation and evaluation (built and approved 2027-01-01)

### 1. Summary of the Phase

**Goal:** choose which model does which job, package one repeated chore as a skill, score the harness on a frozen exam, and fix the weak spots found in Phase 2. All 11 Stages were built **by the harness** (strong writer Opus 5.5, independent mid reviewer Sonnet 5.5) and approved one by one. Only the contracts, my checks and the commits were done by hand.

| Stage | What it built | Tests added | Cost (Stage report) |
|-------|---------------|-------------|---------------------|
| P3.S9 | `edit_file` action: replace one exact piece of text, checked like a write | 22 | $2.76 (3 runs, first two red) |
| P3.S1 | Model routing: policy file, fallback to another tier, one-step escalation, notes | 19 | $0.59 |
| P3.S2 | Skill `stage-gate` (versioned, changelog, idempotent) and the command `--skill stage-gate ID` | 16 | $1.04 |
| P3.S3 | Frozen evaluation set v1 (12 tasks), scoring rules as text, `--freeze-eval` and `--verify-eval` | 27 | $1.29 |
| P3.S11 | Scorer, N-trial runner with a fake source, metrics table, regression check, `--eval-demo`, failure template | 23 | $1.35 |
| P3.S4 | `run_test` goes through the policy and can only run the contract's fixed command | 10 | $0.88 |
| P3.S5 | Real kill-and-resume test: a child process is really killed while saving checkpoints | 6 | $0.47 |
| P3.S6 | `blocked` action: the writer can say it is stuck instead of misusing a dispute | 11 | $1.03 |
| P3.S7 | An unreadable model answer is retried up to 2 times in a row before the run stops | 10 | $0.72 |
| P3.S8 | The approval desk can approve a Phase again (Stages stay approve-once) | 7 | $1.68 (2 runs, first red) |
| P3.S10 | `--routing-compare` (free demo) and `--routing-compare --real` (real models) | 12 | $0.88 |

Total new tests in Phase 3: 163 (623 before, 786 now). The real routing run cost about $0.07 more. Cost of Phase 3: about $12.8 (estimate from the Stage reports). Project total so far: about $32.

Real routing numbers (docs/routing.md, 5 toy tasks, one answer each, single measurements): light (Haiku 5.5) 4/5 correct, $0.0014; mid (Sonnet 5.5) 5/5, $0.0217; strong (Opus 5.5) 5/5, $0.0439; about 2 seconds each.

### 2. How to test the whole Phase

Run these in `C:\Users\ninaf\Desktop\AAIA` in PowerShell.

| Step | Command | Expected result |
|------|---------|-----------------|
| 1 | `.\gradlew.bat cleanTest build --no-daemon` | `BUILD SUCCESSFUL`: 786 tests, 0 failed, 0 skipped (44 engine, 742 harness). |
| 2 | `.\gradlew.bat :harness:cleanTest :harness:test --tests "*P3S*" --no-daemon` | The 163 tests of this Phase pass (edit, routing, skill and idempotency, eval, policy, kill and resume, blocked, retry, re-approval, comparison). |
| 3 | `.\harness\build\install\harness\bin\harness.bat --verify-eval v1` | `eval set v1 is frozen and unchanged` (stored hash ab7926861e35115b42abbe755716237884ad1e4199eb31f9b2d82c78e7328329). |
| 4 | `.\harness\build\install\harness\bin\harness.bat --eval-demo v1 5` | A metrics table for 12 tasks over 5 trials (numbers from a scripted fake source, not real results). |
| 5 | `.\harness\build\install\harness\bin\harness.bat --routing-compare` | A demo table with a fake model (light 4/5, mid 5/5, strong 5/5); no file is written. |

**Results on 2027-01-01:** steps 1 to 5 behaved as expected (786 tests passed, 0 failed; 163 in step 2; the set is frozen and unchanged; the demo table and the routing demo printed).

### 3. Current state of the project

The harness can now run a Stage with real models and score itself. New since Phase 2: the writer can edit a file by exact replacement, say it is stuck, and survive up to two unreadable answers; every loop action (including `run_test`) is checked by the policy; the desk can approve a Phase again; a frozen exam with a scorer exists; the skill `stage-gate` runs the Stage chores in one command; the routing policy is built and backed by real numbers. Phases 4 to 11 (the database itself) are not started.

### 4. Issues that arose

| Issue | What happened | Result |
|-------|---------------|--------|
| P3.S9 needed 3 runs | Run 1: my contract was too thin and the time limit used the wall clock, so the computer going to sleep ended it. Run 2: an unreadable model answer ended the run. Run 3 green. | Both red runs kept as evidence. The unreadable-answer weakness became P3.S7. Keep the PC awake during runs. |
| Fix group added after the Phase 2 review | P3.S4 to P3.S8 fix known weak spots (policy for `run_test`, real kill test, honest "blocked" action, retry, re-approval) | All done by the harness. |
| Contracts contradicted existing tests | P3.S8 run 1 was red: my contract allowed a Stage to be approved twice, but an existing test forbids it. Earlier, a planned "refuse done with nothing written" would have broken an existing test and was dropped. | Contract fixed (Phases only); no test was changed. The writer used the new `blocked` action correctly. Red trace and report kept. |
| Writer has only 20 rounds per loop | Big contracts failed until they dictated exact `edit_file` edits and planned at most about 16 rounds | Contracts now list exact edits and the round count. |
| Routing is built but not used | Real runs still use strong writer and mid reviewer fixed | Reported; wiring `RoutingModel` into real runs needs your decision. |
| Reviewer verdicts are not always consistent | Seen in Phase 2, not fixed | Reported. |

**Known limits (stated honestly):**
- The skill, the eval scorer and the routing comparison were tested with fake models; only `docs/routing.md` is from real models, and it is small (5 toy tasks, single measurements).
- A stale checkpoint is only reported; the time limit still uses the wall clock (a sleeping PC can end a run).
- Hand-built Phases 0 and 1 are labelled as such (question for the lecturer).
- `CLAUDE.md` is still in git history (commit `c7bb79c`); history was not rewritten (question for the lecturer).

### Addendum to Phase 3 (added 2027-01-01): P3.S12 Specialist agents

After the Phase 3 report the user pointed out that every contract named only `harness-agent`, while the plan and the spec want several specialists, each with its own tools. A new Stage P3.S12 was added with the user's approval and built by the harness (green on the first try, $1.35, 9 new tests, 795 tests in total, 0 failed).

- `harness/agents.json` defines the 7 writing specialists (parser-agent, engine-agent, storage-agent, harness-agent, test-agent, ui-agent, docs-agent): role, minimum model tier, tools, and the folders each may write. The reviewer is a separate read-only role; the orchestrator is the controller.
- When a Stage starts, the harness refuses a contract whose agent is unknown, whose files are outside the agent's folders, or whose model tier is below the agent's minimum. The file gateway gives the writer only its agent's tools (docs-agent has no edit_file).
- `harness-agent` stays one of the seven: it is the specialist for harness code. From Phase 4 on, contracts name the matching specialist (P4.S1 uses storage-agent).
- Model routing stays switched off in real runs: the contract's `model` field picks the tier and the agent's tier is only a minimum. Choosing mid for easy Stages is a per-contract decision.
- The Phase had to be approved again after the new Stage (re-approval through the desk, built in P3.S8).

---

## Phase 4: Catalog and types (built and approved 2027-01-01)

### 1. Summary of the Phase

**Goal:** one place that remembers which tables exist and what columns they have. It holds no rows, only the shape of the data. All 4 Stages were built **by the harness**, by the specialist `storage-agent` on the **mid tier** (Sonnet 5.5), with an independent mid reviewer. Only the contracts, my checks and the commits were done by hand.

| Stage | What it built | Tests added | Cost (Stage report) |
|-------|---------------|-------------|---------------------|
| P4.S1 | `Type`: INTEGER, BIGINT, TEXT, BOOLEAN, the Java class each one holds, NULL accepted | 6 | $0.20 (2 runs, first red) |
| P4.S2 | `Column`, `IndexDef`, `TableSchema` (immutable, checked on creation), `indexOf`, `NoSuchColumnException` | 10 | $0.22 |
| P4.S3 | `Catalog`: create, get, exists, list, drop; a failed change leaves the catalog as it was | 12 | $0.17 |
| P4.S4 | `Catalog.addColumn`: append a column at the end; it must allow NULL | 12 | $0.15 |

Total new tests in Phase 4: 40 (795 before, 835 now). Cost of Phase 4: about $0.74. Project total so far: about $33.4 (estimate at list prices).

Decisions made in this Phase: names of tables and columns are case-sensitive; a column added later must allow NULL (old rows will read NULL there; the padding is done in Phase 5 when rows are read).

### 2. How to test the whole Phase

Run these in `C:\Users\ninaf\Desktop\AAIA` in PowerShell.

| Step | Command | Expected result |
|------|---------|-----------------|
| 1 | `.\gradlew.bat :cleanTest :test --tests "com.algebra.lusql.catalog.*" --no-daemon` | Passes: 40 tests (TypeTest 6, TableSchemaTest 10, CatalogTest 12, CatalogAlterTest 12). |
| 2 | `.\gradlew.bat cleanTest build --no-daemon` | `BUILD SUCCESSFUL`: 835 tests, 0 failed, 0 skipped. |

**Results on 2027-01-01:** step 1 passed (40 tests, 0 failed, 0 skipped). Step 2 was run after P4.S4 (835 tests, 0 failed, 0 skipped).

### 3. Current state of the project

The catalog works through the Java API: a table's shape can be defined, altered (add a column), dropped and looked up. Nothing stores rows yet. Phase 5 (storage) is next. Phases 5 to 11 are not started.

### 4. Issues that arose

| Issue | What happened | Result |
|-------|---------------|--------|
| P4.S1 needed 2 runs | Run 1 was red: my test command also ran the filter in the harness subproject, which has no such tests. The writer correctly said it was blocked. | Contract fixed (`:cleanTest :test --tests ...`), leftover files removed with approval, run 2 green. Red trace and report kept. |
| Mid tier first | You chose to try the mid tier first and escalate only if a run fails. | All 4 Stages were green on mid; no escalation needed. |

**Known limits (stated honestly):**
- The catalog is not thread-safe (one user at a time is enough for now).
- Only ALTER ADD COLUMN exists; there is no drop or rename of columns (not in the plan).
- Hand-built Phases 0 and 1 are labelled as such, and `CLAUDE.md` is still in git history (commit `c7bb79c`); both are questions for the lecturer.
---

## Phase 5: Storage engine (built and approved 2027-01-02)

### 1. Summary of the Phase

**Goal:** rows are stored and fetched through one fixed set of operations (insert, get, delete, update, scan), with an in-memory version that can later be swapped for a disk version. All 3 Stages were built **by the harness**, by the specialist `storage-agent` on the **mid tier** (Sonnet 5.5), with an independent mid reviewer. All three were green on the first try. Only the contracts, my checks and the commits were done by hand.

| Stage | What it built | Tests added | Cost (Stage report) |
|-------|---------------|-------------|---------------------|
| P5.S1 | The promises: `RID`, `Row`, `NoSuchRowException`, and the `StorageEngine` interface with 7 documented methods | 11 | $0.22 |
| P5.S2 | `InMemoryStorage`: createTable, dropTable, insert (checked against the catalog), get, scan, NULL padding after ALTER | 18 | $0.20 |
| P5.S3 | Delete with tombstones (no RID ever shifts or is reused), validated update, `StorageListener` hook for indexes | 14 | $0.31 |

Total new tests in Phase 5: 43 (835 before, 878 now). Cost of Phase 5: about $0.73. Project total so far: about $34.1 (estimate at list prices).

Decisions made in this Phase: unknown tables reuse the catalog's `NoSuchTableException`; `delete` of a missing row returns false (deleting twice is harmless); `update` checks table, RID, live row and only then the values; only `Long` numbers are accepted for INTEGER and BIGINT; the listener hook is on `InMemoryStorage` only, because an existing test fixes `StorageEngine` at exactly 7 methods. P5.S3 ran on mid although the plan said strong (you chose mid first); it was enough.

### 2. How to test the whole Phase

Run these in `C:\Users\ninaf\Desktop\AAIA` in PowerShell.

| Step | Command | Expected result |
|------|---------|-----------------|
| 1 | `.\gradlew.bat :cleanTest :test --tests "com.algebra.lusql.storage.*" --no-daemon` | Passes: 43 tests (StorageContractTest 11, InMemoryStorageTest 18, TombstoneTest 14). |
| 2 | `.\gradlew.bat cleanTest build --no-daemon` | `BUILD SUCCESSFUL`: 878 tests, 0 failed, 0 skipped. |

**Results on 2027-01-02:** step 1 passed (43 tests, 0 failed, 0 skipped). Step 2 was run after P5.S3 (878 tests, 0 failed, 0 skipped).

### 3. Current state of the project

The catalog (Phase 4) holds the shapes of tables and the storage (Phase 5) holds the rows, through the Java API. Rows are checked against the catalog, old rows read NULL in columns added later, and RIDs stay stable through deletes. Nothing is saved to disk yet and no SQL is parsed yet. Phase 6 (tokenizer and parser) is next. Phases 6 to 11 are not started.

### 4. Issues that arose

| Issue | What happened | Result |
|-------|---------------|--------|
| No red runs | All three Stages were green on the first try on the mid tier. | No escalation to strong was needed. |
| Contract traps avoided | A test expecting `delete` to throw in P5.S2 would have clashed with P5.S3, and adding the hook to `StorageEngine` would have broken an existing test. | Both were handled in the contracts, not by changing tests. |
| Harness report wording | The "How it fits" line of the Stage report prints the whole contract text. | Cosmetic, left as is. |

**Known limits (stated honestly):**
- The storage is in memory only, and not thread-safe.
- Dead slots are never reused or compacted, so a table that is updated and deleted a lot only grows (disk storage is Phase 10, Track A).
- Listener exceptions are not handled: a listener that throws leaves the change in place (to be decided in Phase 9, when real indexes use the hook).
- Hand-built Phases 0 and 1 are labelled as such, and `CLAUDE.md` is still in git history (commit `c7bb79c`); both are questions for the lecturer.
---

## Phase 6: Tokenizer and parser (built and approved 2027-01-02)

### 1. Summary of the Phase

**Goal:** turn a sentence like `SELECT name FROM users WHERE age > 30;` into a tree that later parts can run. Grammar only: nothing is looked up in the catalog. All 6 Stages were built **by the harness**: five by `parser-agent` on the **mid tier** (Sonnet 5.5) and the grammar document by `docs-agent` on the **light tier** (Haiku 5.5), each with an independent mid reviewer. All six were green on the first try. Only the contracts, my checks and the commits were done by hand.

| Stage | What it built | Tests added | Cost (Stage report) |
|-------|---------------|-------------|---------------------|
| P6.S1 | Tokenizer: keywords (any case), names, integers (also negative), strings with the `''` escape, operators, punctuation, 1-based positions, 30 reserved words, `SqlSyntaxException` | 21 | $0.33 |
| P6.S2 | Syntax tree: sealed `Expr` (ColumnRef, Literal, BinaryExpr, IsNull) and sealed `Statement` (7 kinds) as immutable records, ready for aliases and joins | 16 | $0.29 |
| P6.S3 | Expression parser: OR before AND before comparisons, left to right, brackets, `IS [NOT] NULL`, nesting limit 100, errors with positions | 14 | $0.23 |
| P6.S4 | DDL rules: `CREATE TABLE`, `DROP TABLE [IF EXISTS]`, `ALTER TABLE ADD COLUMN` | 15 | $0.29 |
| P6.S6 | DML rules: `INSERT`, `UPDATE`, `DELETE`, single-table `SELECT` | 14 | $0.32 |
| P6.S5 | `docs/grammar.md`: the supported grammar, reserved words, errors, out-of-scope list and a table saying which test backs each form | 0 (document) | $0.08 |

Total new tests in Phase 6: 80 (878 before, 958 now). Cost of Phase 6: about $1.54. Project total so far: about $35.6 (estimate at list prices).

Decisions made in this Phase: positions are 1-based; a negative number is one token; reserved words already include words for later Phases (JOIN, INNER, ON, INDEX, USING, AS); type names are ordinary names; no `!=`; no prefix `NOT` (only `IS NOT NULL`); `Select` already has an alias slot and a join list so Phase 8 changes no existing record; the parser accepts `NOT NULL` in ALTER (the catalog refuses it); one statement per text; the mid tier was enough for the precedence Stage although the plan said strong.

### 2. How to test the whole Phase

Run these in `C:\Users\ninaf\Desktop\AAIA` in PowerShell.

| Step | Command | Expected result |
|------|---------|-----------------|
| 1 | `.\gradlew.bat :cleanTest :test --tests "com.algebra.lusql.lexer.*" --tests "com.algebra.lusql.parser.*" --no-daemon` | Passes: 80 tests (LexerTest 21, AstTest 16, ExpressionParserTest 14, DdlParserTest 15, DmlParserTest 14). |
| 2 | `.\gradlew.bat cleanTest build --no-daemon` | `BUILD SUCCESSFUL`: 958 tests, 0 failed, 0 skipped. |
| 3 | Open `docs/grammar.md` | The grammar page; every form in section 9 names a test that exists. |

**Results on 2027-01-02:** step 1 passed (80 tests, 0 failed, 0 skipped). Step 2 passed (958 tests, 0 failed, 0 skipped). Step 3: I checked by script that all 42 test names in the page exist, that its 30 reserved words equal the list in the code, and that its 6 error examples appear in the tests.

### 3. Current state of the project

The program can now read SQL text and turn it into a tree, with clear errors that show the position. The catalog (Phase 4) and the storage (Phase 5) exist beside it, but nothing connects them yet: no SQL is run. Phase 7 (analyzer and executor) is next. Phases 7 to 11 are not started.

### 4. Issues that arose

| Issue | What happened | Result |
|-------|---------------|--------|
| No red runs | All six Stages were green on the first try. | No escalation to a stronger tier was needed. |
| Contract traps avoided | A sealed tree cannot get a new kind later without breaking an exhaustive-switch test, and a record cannot get a new field without breaking old tests; some error messages will change when Phases 8 and 9 add aliases and INDEX forms. | The tree was designed complete now (aliases, joins); tests avoid asserting messages that later Phases will widen. |
| Doc Stage cannot be tested by a test | The grammar page is text. | The page names a test for every form; I checked the names by script; the reviewer reads the table. |
| Reviewer could not verify names | The reviewer said so in its verdict for P6.S5. | My script check filled the gap and is logged. |

**Known limits (stated honestly):**
- The tokenizer turns words into upper case with the computer's default language settings. On a computer set to Turkish, a lower-case `i` in a keyword such as `insert` might not be recognised. Not fixed (a fix needs a contract change and a harness redo); written into `docs/grammar.md`.
- Tree nodes do not keep source positions, so errors found later (Phase 7) cannot point at a position.
- Aliases and JOIN are not parsed yet (Phase 8); `CREATE INDEX` comes in Phase 9.
- Hand-built Phases 0 and 1 are labelled as such, and `CLAUDE.md` is still in git history (commit `c7bb79c`); both are questions for the lecturer.