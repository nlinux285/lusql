package com.algebra.lusql.harness.approval;

import com.algebra.lusql.harness.gate.DisputeNote;
import com.algebra.lusql.harness.gate.DisputeStore;
import com.algebra.lusql.harness.gate.TestLock;
import com.algebra.lusql.harness.log.LogEntry;
import com.algebra.lusql.harness.log.LogWriter;
import com.algebra.lusql.harness.plan.PlanFile;
import com.algebra.lusql.harness.state.RunState;
import com.algebra.lusql.harness.state.RunStateStore;
import com.algebra.lusql.harness.state.RunStatus;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;

/**
 * The human's desk: the only place where a waiting Stage or Phase is approved or rejected, and where
 * a test dispute is decided. Each decision is written to LOG.md and to the saved run state. The agent
 * has no way to call it.
 */
public final class ApprovalDesk {

    private static final Pattern STAGE_ID = Pattern.compile("P\\d+\\.[A-Z]\\d+");
    private static final String HUMAN = "human (via harness)";

    private final Path root;
    private final ApprovalStore approvals;
    private final RunStateStore stateStore;
    private final DisputeStore disputes;
    private final LogWriter log;
    private final PlanFile plan;
    private final TestLock lock;
    private final Clock clock;

    public ApprovalDesk(Path root, ApprovalStore approvals, RunStateStore stateStore, DisputeStore disputes,
            LogWriter log, PlanFile plan, TestLock lock, Clock clock) {
        this.root = root;
        this.approvals = approvals;
        this.stateStore = stateStore;
        this.disputes = disputes;
        this.log = log;
        this.plan = plan;
        this.lock = lock;
        this.clock = clock;
    }

    /** Approves the Stage or Phase that is waiting. Returns a plain sentence for the human. */
    public String approve(String id) throws IOException {
        RunState state = requireWaiting(id);
        Instant now = clock.instant();
        boolean again = !STAGE_ID.matcher(id).matches() && approvals.isApproved(id);
        String earlier = again ? approvals.load().get(id).recordedAt().toString() : "";
        if (again) {
            approvals.approveAgain(id, ApprovalStore.SOURCE_HARNESS, now,
                    "approved again by the human with --approve (earlier approval at " + earlier + " is kept in LOG.md)");
        } else {
            approvals.approve(id, ApprovalStore.SOURCE_HARNESS, now, "approved by the human with --approve");
        }
        String message;
        RunState next;
        if (STAGE_ID.matcher(id).matches()) {
            if (allStagesOfPhaseApproved(state.phase())) {
                next = new RunState(state.phase(), null, 0, RunStatus.WAITING_FOR_APPROVAL, state.testFingerprints(), now);
                message = "Stage " + id + " approved. All Stages of " + state.phase() + " are approved: the Phase report is "
                        + "next, then approve the Phase with --approve " + state.phase() + ".";
            } else {
                next = new RunState(state.phase(), null, 0, RunStatus.IDLE, state.testFingerprints(), now);
                message = "Stage " + id + " approved. The next Stage may start.";
            }
        } else {
            next = new RunState(state.phase(), null, 0, RunStatus.IDLE, state.testFingerprints(), now);
            message = "Phase " + id + " approved. The next Phase may start.";
        }
        stateStore.save(next);
        log.append(new LogEntry(id, HUMAN, "Approved " + id + (again ? " again (earlier approval at " + earlier + ")." : "."), List.of(), "not applicable (human decision)", 0,
                "The human approved " + id + " with --approve."));
        return message;
    }

    /** Rejects the Stage or Phase that is waiting. The note says what must change. */
    public String reject(String id, String note) throws IOException {
        requireNote(note);
        RunState state = requireWaiting(id);
        String stage = STAGE_ID.matcher(id).matches() ? id : null;
        stateStore.save(new RunState(state.phase(), stage, 0, RunStatus.STOPPED, state.testFingerprints(), clock.instant()));
        log.append(new LogEntry(id, HUMAN, "Rejected " + id + ". Note: " + note.strip(), List.of(),
                "not applicable (human decision)", 0, "The human rejected " + id + "; it is not approved and must be reworked."));
        return id + " rejected and logged. It can be run again.";
    }

    /** The human has fixed the disputed test. The lock is renewed from the files as they are now. */
    public String acceptDispute(String stageId, String note) throws IOException {
        requireNote(note);
        DisputeNote dispute = requireDispute(stageId);
        RunState state = stateStore.load().orElseThrow(() -> new ApprovalException("no saved run state"));
        Map<String, String> renewed = lock.fingerprints(root);
        stateStore.save(new RunState(state.phase(), stageId, 0, RunStatus.STOPPED, renewed, clock.instant()));
        disputes.clear();
        log.append(new LogEntry(stageId, HUMAN, "Test dispute ACCEPTED for '" + dispute.test() + "' (agent's reason: "
                + dispute.reason() + "). Note: " + note.strip(), List.of(), "not applicable (human decision)", 0,
                "The human corrected the test and the lock was renewed from the files as they are now."));
        return "Dispute accepted and logged. The test lock was renewed (" + renewed.size() + " files). The Stage can be run again.";
    }

    /** The human keeps the test as it is: the agent must fix the code. */
    public String keepTest(String stageId, String note) throws IOException {
        requireNote(note);
        DisputeNote dispute = requireDispute(stageId);
        RunState state = stateStore.load().orElseThrow(() -> new ApprovalException("no saved run state"));
        stateStore.save(new RunState(state.phase(), stageId, 0, RunStatus.STOPPED, state.testFingerprints(), clock.instant()));
        disputes.clear();
        log.append(new LogEntry(stageId, HUMAN, "Test dispute REJECTED: the test '" + dispute.test() + "' stays as it is. "
                + "Note: " + note.strip(), List.of(), "not applicable (human decision)", 0,
                "The human kept the test. The agent must fix the code."));
        return "Test kept and logged. The Stage can be run again; the agent must fix the code.";
    }

    private RunState requireWaiting(String id) throws IOException {
        RunState state = stateStore.load().orElseThrow(() -> new ApprovalException("nothing is waiting for approval"));
        if (state.status() != RunStatus.WAITING_FOR_APPROVAL) {
            throw new ApprovalException("nothing is waiting for approval (the harness is " + state.status().label() + ")");
        }
        if (disputes.load().isPresent()) {
            throw new ApprovalException("a test dispute is open: decide it first with --accept-dispute or --keep-test");
        }
        String waiting = state.stage() != null ? state.stage() : state.phase();
        if (!waiting.equals(id)) {
            throw new ApprovalException("waiting for the decision on " + waiting + ", not " + id);
        }
        return state;
    }

    private DisputeNote requireDispute(String stageId) throws IOException {
        DisputeNote dispute = disputes.load().orElseThrow(() -> new ApprovalException("there is no open test dispute"));
        if (!dispute.stage().equals(stageId)) {
            throw new ApprovalException("the open dispute belongs to " + dispute.stage() + ", not " + stageId);
        }
        return dispute;
    }

    private static void requireNote(String note) {
        if (note == null || note.isBlank()) {
            throw new ApprovalException("a note is required (--note \"...\")");
        }
    }

    /** True if the plan lists Stages for the Phase and every one of them is approved. */
    private boolean allStagesOfPhaseApproved(String phase) throws IOException {
        if (!Files.exists(root.resolve("PLAN.md"))) {
            return false;
        }
        List<String> stages = plan.stageIds().stream().filter(s -> s.startsWith(phase + ".")).toList();
        if (stages.isEmpty()) {
            return false;
        }
        Map<String, ApprovalStore.Approval> approved = approvals.load();
        return stages.stream().allMatch(approved::containsKey);
    }
}
