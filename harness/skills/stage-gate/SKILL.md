---
name: stage-gate
version: 1.0.0
description: Run the Stage test and the whole test set, then mark the Stage's Tasks done in PLAN.md and write one LOG.md entry
trigger: harness --skill stage-gate <StageID>
---

# stage-gate

## What it does

The skill runs these steps in order:

1. Run the Stage test command from contracts/<ID>.json.
2. Run the whole test set.
3. If both passed, mark every Task of the Stage done in PLAN.md.
4. Then write one LOG.md entry whose id is '<ID> (stage-gate)'.

If a step fails, the later steps are not run.

## How to start it

Run this command from the project folder:

    harness --skill stage-gate P4.S1

Exit code 0 means the gate passed or the Stage was already done. Exit code 1 means a step failed.

## Idempotency

Running the skill twice has the same effect as running it once. If LOG.md already has an entry with id '<ID> (stage-gate)', no second entry is written. Tasks that are already done are not touched.

## Recovery

On a failure nothing is marked in PLAN.md and nothing is logged. A notice file state/notices/stage-gate-<ID>.txt says which step failed and shows the end of the output. Fix the code or the test the normal way, then run the skill again. The notice file is removed by the next successful run.

If LOG.md was edited by hand and the harness says it was tampered with, restore the old bytes from git and only append to the file from then on.
