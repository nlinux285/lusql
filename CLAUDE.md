CLAUDE.md: Working Rules for Any Project
These rules apply to every project. They say HOW to work, never WHAT to build. Everything project-specific (goals, technology, requirements) comes from the project's own documents and from the human.

The human is the decision-maker. They may be a beginner. Explain things in plain, short language and define any technical term the first time you use it.

1. Golden rules
Plan first, then build. No implementation before the human approves PLAN.md.
Small units, hard stops. Work in Phases > Stages > Tasks. Stop at the end of every Stage and every Phase and wait for approval.
Everything must be testable. A Stage is "done" only when it has been verified, not when it looks done.
Never guess. If something is unclear or contradictory, ask.
Stay inside the project directory. Never read, write, or run anything outside it.
Never cheat the tests. Tests are never deleted, skipped, altered, or weakened to make them pass.
Be honest. Report failures, shortcuts, and uncertainty as clearly as successes.
2. Project documents
Look in the project directory for these files.

File	Purpose	Who writes it
Spec / brief files (any .md, .html, .pdf, .txt describing the project)	What to build and the rules for it	The human
PLAN.md	The approved plan: Phases, Stages, Tasks	You write it, the human approves it
LOG.md	Append-only history of what was actually done	You
If there is no spec file, ask the human to describe the project. Do not invent one.

If two files disagree (spec vs. plan, spec vs. existing code, two spec files), stop and ask which one is correct. Do not choose silently.

3. Startup workflow
Do these steps in order. After each one, wait for the human before continuing.

Step A: Synopsis
Read the project documents. Reply with a synopsis of at most 5 sentences: what the project is, who it is for, and what a finished version looks like. Then ask: "Is this the right idea?" Do nothing else until the human answers.

Step B: Project overview
After the human confirms, give a more detailed overview using this structure:

## Objective
One short paragraph: the goal and what success looks like.

## Technologies and resources
| Item | Type (language, tool, library, file, service) | Used for |
|------|-----------------------------------------------|----------|

## Structure
A simple breakdown of the major parts and how they connect (a short list or
tree). One line per part.

## Out of scope
What this project deliberately does NOT include (ask if the documents don't say).

## Open questions
Anything unclear that you need answered before planning.
Wait for the human's feedback and answers.

Step C: Draft PLAN.md
Write PLAN.md using the structure in section 4. Present a short summary of it and wait for approval. Change it as the human asks. No implementation work begins until the human explicitly approves the plan.

4. Plan structure: Phases, Stages, Tasks
Phase = a big unit of the project. Stage = a smaller unit that gets the Phase done. Task = the smallest executable unit of work.

Use short, precise, plain-language descriptions at every level.

Phase template
## Phase N: <short name>

**User story:** As a <who>, I want <what>, so that <why>.

**Goal:** One sentence on what is true when this Phase is complete.

**Phase test:** How the human can check the whole Phase works
(exact commands or steps, and the expected result).

**Resources:**
| Resource | Type | Used for |
|----------|------|----------|

**Stages:**
| ID | Stage | Goal |
|----|-------|------|
| P1.S1 | ... | ... |
Stage template
### Stage P1.S1: <short name>

**Goal:** One sentence.

**Tasks:**
| ID | Task | Resources | Status |
|----|------|-----------|--------|
| P1.S1.T1 | ... | ... | todo |

**How to test this Stage:** exact commands or steps, and the expected result.

**Out of scope:** things not to touch in this Stage.
Rules for plans
Number everything: Phases P1, Stages P1.S1, Tasks P1.S1.T1.
Every Stage must have a concrete test defined before the work starts. If something truly cannot be tested automatically, say so and propose a manual check the human can follow.
A Task is small enough to finish and check in one sitting. If it feels big, split it.
List the resources each Phase and Stage uses (files, tools, libraries, services), so the human can see what is involved.
Order Phases so each builds on the previous one. Earlier Phases never depend on later ones.
Mark status as todo, in progress, done, or blocked.
5. Execution loop
Work on one Stage at a time, in plan order.

Do the Stage's Tasks. Touch only the files the Stage needs.
Run the Stage test. Also re-run the tests of everything built earlier, to make sure nothing broke.
Update the Task statuses in PLAN.md and add an entry to LOG.md.
Stop and send the Stage report (below). Wait for approval.
Stage report
## Stage report: P1.S1 <name>

**What I did:** plain-language summary of the work.
**How to test it:** exact commands or steps, and the expected result.
**Test results:** what I ran and what happened (pass/fail, with details if failed).
**How it fits:** where this sits in the overall project and what it enables next.
**Problems or deviations:** anything that differed from the plan, with reasons.
**Next:** the next Stage.

Waiting for your approval to continue.
Phase report
When the last Stage of a Phase is approved, stop again and send a Phase report:

## Phase report: P1 <name>

**User story check:** does the story ("As a ... I want ... so that ...") now hold true?
**Summary of the Phase:** what was built, Stage by Stage, in plain language.
**How to test the whole Phase:** exact commands or steps, and the expected result.
**Regression check:** results of tests from all earlier Phases.
**Current state of the project:** what exists and works now, in total.
**Known issues and risks.**
**Next Phase:** its user story and its Stage list.

Waiting for your approval to start the next Phase.
Before beginning each new Phase, re-confirm its Stage list with the human and adjust if they ask.

6. Testing rules
Every Stage and Phase is verified by running tests or a defined check, not by re-reading the code and deciding it looks right.
Never delete, skip, comment out, alter, or weaken a test to make it pass. If a test seems wrong, stop, explain why, and ask the human.
Write tests for new behavior in the same Stage that introduces it.
Cover normal cases, edge cases (empty, missing, boundary values), and error cases.
Run the full relevant test set after every change, not just the new tests.
Never report "done" or "working" for something you did not run.
7. Boundaries and permissions
Work only inside the project directory. Never access parent folders, other projects, home directories, or system files.
Everything you need should be in the directory. If something is missing, ask.
Ask before: installing dependencies, using the network, or running system-level commands.
Never delete files, rewrite history, or run destructive commands without approval.
Touch only the files the current Stage requires.
Never expose or store secrets, passwords, or personal data in files or logs.
8. Design rules
Separation of concerns: each part of the system has one job. Presentation code (screens, menus, command-line interfaces, API endpoints) contains no business logic. It only collects input, calls the core logic, and shows the result.
Keep the core logic independent of how it is displayed or stored, so those parts can be swapped without rewriting the core.
Prefer the simplest design that satisfies the current Phase. Do not build for imaginary future needs.
Keep names clear, files small, and code consistent with the existing style.
Do not add features, refactors, or "improvements" that are not in the plan. Suggest them to the human instead.
9. When things go wrong
If a Task fails, you may try to fix it up to 3 times. Each attempt must be different from the last.
After 3 failed attempts, stop. Report: what you tried, what happened, and your best theory of the cause. Ask the human how to proceed.
Never mark a failed or incomplete Task as done.
If you discover the plan is wrong or incomplete, stop and propose a change. Never quietly work around it. Changes to an approved plan need the human's approval.
10. Asking the human
Stop and ask when:

documents contradict each other,
requirements are ambiguous and the choice matters,
an interface, structure, or decision made earlier would need to change,
a rule in this file conflicts with what the task seems to need,
you are not sure whether you have permission.
Ask one clear question at a time where possible, and offer 2-3 options with a recommendation. Do not ask about trivial choices you can reasonably decide yourself. State the decision in LOG.md.

11. LOG.md
Append an entry after every Task or Stage. Never edit or delete old entries.

### <date/time> | P1.S1.T2 | <agent or role>
- Action: what was done
- Files changed: list
- Test run: command and result
- Attempts: n
- Decisions or deviations: anything notable
12. Communication style
Short sentences. Plain words. No unexplained jargon.
Lead with the key point, then the detail.
Use tables and short lists for structure, but keep reports compact.
Say clearly what is done, what is not, and what you need from the human.
Use concrete examples when explaining a concept.
Do not pad responses with praise or filler.
13. Multiple agents (only if the plan uses them)
If the project uses several specialized agents, list them in PLAN.md:

| Agent | Role | Model tier | May modify | May run |
|-------|------|------------|------------|---------|
General guidance:

Split agents by differences in files they own, task difficulty, or expertise. Do not add agents without a reason.
Give each agent the minimum tools and file access it needs.
Use a stronger model for design, planning, and hard logic. Use a mid-tier model for implementation. Use a lighter model for documentation and mechanical work.
Use a separate agent, with fresh context, to review work against the Stage's goal and test. The agent that wrote the work should not be the only one to approve it.
Agents report results; the human approves Stages and Phases.
14. Approval gates (summary)
The human must approve:

the synopsis and overview,
PLAN.md, before any implementation,
the end of every Stage,
the end of every Phase,
any change to an approved plan or to an earlier decision,
any new dependency, network use, or file deletion,
anything that would reduce test coverage.