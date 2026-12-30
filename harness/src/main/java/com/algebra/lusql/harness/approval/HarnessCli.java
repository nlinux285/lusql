package com.algebra.lusql.harness.approval;

import com.algebra.lusql.harness.HarnessException;
import com.algebra.lusql.harness.gate.DisputeStore;
import com.algebra.lusql.harness.gate.TestLock;
import com.algebra.lusql.harness.log.LogWriter;
import com.algebra.lusql.harness.plan.PlanFile;
import com.algebra.lusql.harness.state.RunStateStore;
import java.io.IOException;
import java.io.PrintStream;
import java.nio.file.Path;
import java.time.Clock;

/**
 * The human's commands. This class only reads the command line, calls the {@link ApprovalDesk} and
 * prints the answer; it holds no rules of its own.
 *
 * <pre>
 *   --approve ID                      approve the Stage or Phase that is waiting
 *   --reject ID --note "text"         reject it and say what must change
 *   --accept-dispute ID --note "text" the test was wrong and you fixed it: renew the lock
 *   --keep-test ID --note "text"      the test is right: the agent must fix the code
 * </pre>
 *
 * <p>Exit codes: 0 done, 1 refused or failed, 2 the command line was not understood.
 */
public final class HarnessCli {

    static final String USAGE = String.join("\n",
            "Usage:",
            "  --approve ID                       approve the Stage or Phase that is waiting for you",
            "  --reject ID --note \"text\"          reject it and say what must change",
            "  --accept-dispute ID --note \"text\"  the disputed test was wrong and you fixed it: renew the test lock",
            "  --keep-test ID --note \"text\"       the disputed test is right: the agent must fix the code");

    private HarnessCli() {
    }

    public static int run(String[] args, Path root, PrintStream out, PrintStream err, Clock clock) {
        if (args.length == 0) {
            err.println(USAGE);
            return 2;
        }
        String command = args[0];
        if (command.equals("--stage")) {
            err.println("error: --stage is not available yet; running a Stage through the harness is added in P1.S4.");
            return 2;
        }
        boolean needsNote = command.equals("--reject") || command.equals("--accept-dispute") || command.equals("--keep-test");
        if (!needsNote && !command.equals("--approve")) {
            err.println("error: unknown command '" + command + "'");
            err.println(USAGE);
            return 2;
        }
        if (args.length < 2 || args[1].startsWith("--")) {
            err.println("error: " + command + " needs an ID, for example P1.S3");
            return 2;
        }
        String id = args[1];
        String note = null;
        if (needsNote) {
            if (args.length != 4 || !args[2].equals("--note")) {
                err.println("error: " + command + " needs: " + command + " " + id + " --note \"text\"");
                return 2;
            }
            note = args[3];
        } else if (args.length != 2) {
            err.println("error: --approve takes exactly one ID");
            return 2;
        }

        try {
            Path state = root.resolve("state");
            ApprovalDesk desk = new ApprovalDesk(root, new ApprovalStore(state.resolve("approvals.json")),
                    new RunStateStore(state.resolve("run.json")), new DisputeStore(state.resolve("dispute.json")),
                    new LogWriter(root.resolve("LOG.md"), state.resolve("log.checkpoint.json"), clock),
                    new PlanFile(root.resolve("PLAN.md")), TestLock.standard(), clock);
            String message = switch (command) {
                case "--approve" -> desk.approve(id);
                case "--reject" -> desk.reject(id, args[3]);
                case "--accept-dispute" -> desk.acceptDispute(id, args[3]);
                default -> desk.keepTest(id, args[3]);
            };
            out.println(message);
            return 0;
        } catch (HarnessException | IOException e) {
            err.println("error: " + e.getMessage());
            return 1;
        }
    }
}
