package com.algebra.lusql.harness.approval;

import com.algebra.lusql.harness.contract.StageContract;
import com.algebra.lusql.harness.state.RunState;
import com.algebra.lusql.harness.state.RunStatus;
import java.io.IOException;
import java.util.Map;
import java.util.Optional;

/**
 * Decides whether a Stage may start, before any work is done. The rules (phase order and the human
 * stop):
 * <ol>
 *   <li>Nothing may start while something is waiting for the human's approval or decision.</li>
 *   <li>A Stage of Phase N+1 is refused until Phase N is approved.</li>
 *   <li>Every Stage the form depends on must be approved.</li>
 *   <li>A Stage that is already approved is not run again (a change is a new Stage, plan question Q13).</li>
 * </ol>
 */
public final class StartGuard {

    private final ApprovalStore approvals;

    public StartGuard(ApprovalStore approvals) {
        this.approvals = approvals;
    }

    /** @throws StartRefusedException with the reason, if the Stage may not start */
    public void check(StageContract contract, Optional<RunState> state) throws IOException {
        if (state.isPresent() && state.get().status() == RunStatus.WAITING_FOR_APPROVAL) {
            RunState waiting = state.get();
            String what = waiting.stage() != null ? "Stage " + waiting.stage() : "Phase " + waiting.phase();
            throw new StartRefusedException("cannot start " + contract.id() + ": " + what
                    + " is waiting for your decision (approve or reject it first)");
        }
        Map<String, ApprovalStore.Approval> approved = approvals.load();
        String phase = contract.id().substring(0, contract.id().indexOf('.'));
        int number = Integer.parseInt(phase.substring(1));
        if (number > 0) {
            String previous = "P" + (number - 1);
            if (!approved.containsKey(previous)) {
                throw new StartRefusedException("cannot start " + contract.id() + ": Phase " + previous
                        + " has not been approved yet");
            }
        }
        for (String dependency : contract.dependsOn()) {
            if (!approved.containsKey(dependency)) {
                throw new StartRefusedException("cannot start " + contract.id() + ": it depends on " + dependency
                        + ", which has not been approved yet");
            }
        }
        if (approved.containsKey(contract.id())) {
            throw new StartRefusedException("cannot start " + contract.id() + ": it is already approved "
                    + "(a change request becomes a new Stage)");
        }
    }
}
