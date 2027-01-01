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
import com.algebra.lusql.harness.orchestrator.DryRun;
import com.algebra.lusql.harness.orchestrator.HarnessServices;
import com.algebra.lusql.harness.orchestrator.StageRunner;

/**
 * The human's commands. This class only reads the command line, calls the {@link ApprovalDesk} and
 * prints the answer; it holds no rules of its own.
 *
 * <pre>
 *   --stage ID                        run a Stage (its form is contracts/ID.json); never approves it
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
            "  --stage ID                         run the Stage with the agents, the green gate, the reviewer and a trace",
            "  --approve ID                       approve the Stage or Phase that is waiting for you",
            "  --reject ID --note \"text\"          reject it and say what must change",
            "  --accept-dispute ID --note \"text\"  the disputed test was wrong and you fixed it: renew the test lock",
            "  --keep-test ID --note \"text\"       the disputed test is right: the agent must fix the code",
            "  --dry-run                          practice run of a toy Stage with a fake model in a temp folder",
            "  --skill stage-gate ID              run the reusable stage-gate skill: Stage test and all tests, mark Tasks done, one LOG entry",
            "  --freeze-eval VERSION              freeze an evaluation set: store the fingerprints of its files (once per version)",
            "  --verify-eval VERSION              check that a frozen evaluation set is unchanged",
            "  --eval-demo VERSION [N]            score the frozen exam N times (default 5) with a scripted fake source and print the metrics table (no model, no cost)",
            "  --routing-compare [--real]         compare the three model tiers on 5 toy tasks: without --real a free demo with a fake model; with --real the real models answer (costs a little money) and docs/routing.md is written");

    private HarnessCli() {
    }

    /** Makes the models, shell and clock for a real run. Tests hand in a fake one. */
    @FunctionalInterface
    public interface ServicesFactory {
        HarnessServices create(Path root) throws IOException;
    }

    public static int run(String[] args, Path root, PrintStream out, PrintStream err, Clock clock) {
        return run(args, root, out, err, clock, HarnessServices::real);
    }

    public static int run(String[] args, Path root, PrintStream out, PrintStream err, Clock clock,
            ServicesFactory services) {
        if (args.length == 0) {
            err.println(USAGE);
            return 2;
        }
        String command = args[0];
        if (command.equals("--stage")) {
            return stage(args, root, out, err, services);
        }
        if (command.equals("--routing-compare")) {
            return com.algebra.lusql.harness.compare.RoutingCompareCommand.run(args, root, out, err, clock);
        }
        if (command.equals("--eval-demo")) {
            return evalDemo(args, root, out, err);
        }
        if (command.equals("--freeze-eval") || command.equals("--verify-eval")) {
            return eval(args, root, out, err, clock);
        }
        if (command.equals("--skill")) {
            return skill(args, root, out, err, clock, services);
        }
        if (command.equals("--dry-run")) {
            return dryRun(args, out, err);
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

    /** Runs the toy Stage with the fake model in a throw-away folder and shows what it produced. */
    private static int dryRun(String[] args, PrintStream out, PrintStream err) {
        if (args.length != 1) {
            err.println("error: --dry-run takes no other arguments");
            return 2;
        }
        try {
            Path dir = java.nio.file.Files.createTempDirectory("lusql-dry-run-");
            StageRunner.Summary summary = DryRun.run(dir);
            out.println(summary.report());
            out.println("Dry run folder: " + dir);
            out.println("Trace: " + summary.tracePath());
            out.println("Stage report file: " + summary.reportPath());
            out.println("Outcome: " + summary.result().outcome());
            return summary.result().outcome().isGreen() ? 0 : 1;
        } catch (HarnessException | IOException e) {
            err.println("error: " + e.getMessage());
            return 1;
        }
    }

    /** Scores the frozen exam with the scripted fake source: --eval-demo v1 [N]. */
    private static int evalDemo(String[] args, Path root, PrintStream out, PrintStream err) {
        if (args.length < 2 || args.length > 3 || !args[1].matches("v[0-9]+")) {
            err.println("error: --eval-demo needs a version like v1 and an optional number of trials");
            return 2;
        }
        int trials = 5;
        if (args.length == 3) {
            try {
                trials = Integer.parseInt(args[2]);
            } catch (NumberFormatException e) {
                err.println("error: the number of trials must be a whole number");
                return 2;
            }
        }
        Path dir = root.resolve("harness").resolve("eval").resolve(args[1]);
        try {
            com.algebra.lusql.harness.eval.EvalFreeze.Verdict verdict = com.algebra.lusql.harness.eval.EvalFreeze.verify(dir);
            if (!verdict.ok()) {
                err.println("error: eval set " + args[1] + " is not frozen and unchanged: " + String.join("; ", verdict.problems()));
                return 1;
            }
            com.algebra.lusql.harness.eval.EvalSet set = com.algebra.lusql.harness.eval.EvalSet.load(dir);
            com.algebra.lusql.harness.eval.EvalReport report = com.algebra.lusql.harness.eval.EvalRunner.run(set, trials, com.algebra.lusql.harness.eval.EvalRunner.demoSource());
            out.println(report.table());
            out.println("(demo numbers from a scripted fake source: not real results)");
            return 0;
        } catch (IllegalArgumentException | IOException e) {
            err.println("error: " + e.getMessage());
            return 1;
        }
    }

    /** Freezes or checks an evaluation set: --freeze-eval v1 or --verify-eval v1. */
    private static int eval(String[] args, Path root, PrintStream out, PrintStream err, Clock clock) {
        if (args.length != 2 || !args[1].matches("v[0-9]+")) {
            err.println("error: " + args[0] + " needs a version like v1");
            return 2;
        }
        Path dir = root.resolve("harness").resolve("eval").resolve(args[1]);
        try {
            if (args[0].equals("--freeze-eval")) {
                out.println(com.algebra.lusql.harness.eval.EvalFreeze.freeze(dir, clock));
                return 0;
            }
            com.algebra.lusql.harness.eval.EvalFreeze.Verdict verdict = com.algebra.lusql.harness.eval.EvalFreeze.verify(dir);
            if (verdict.ok()) {
                out.println("eval set " + args[1] + " is frozen and unchanged");
                return 0;
            }
            err.println("eval set " + args[1] + " FAILED the freeze check:");
            for (String problem : verdict.problems()) {
                err.println("  " + problem);
            }
            return 1;
        } catch (IllegalArgumentException | IllegalStateException | IOException e) {
            err.println("error: " + e.getMessage());
            return 1;
        }
    }

    /** Runs the reusable stage-gate skill for one Stage: --skill stage-gate ID. */
    private static int skill(String[] args, Path root, PrintStream out, PrintStream err, Clock clock, ServicesFactory services) {
        if (args.length != 3 || args[1].startsWith("--") || args[2].startsWith("--")) {
            err.println("error: --skill needs: --skill stage-gate ID");
            return 2;
        }
        if (!args[1].equals(com.algebra.lusql.harness.skills.StageGateSkill.NAME)) {
            err.println("error: unknown skill '" + args[1] + "' (known: stage-gate)");
            return 2;
        }
        try {
            HarnessServices harness = services.create(root);
            LogWriter log = new LogWriter(root.resolve("LOG.md"), root.resolve("state").resolve("log.checkpoint.json"), clock);
            com.algebra.lusql.harness.skills.StageGateSkill skill = new com.algebra.lusql.harness.skills.StageGateSkill(
                    root, harness.shell(), harness.commands(), new PlanFile(root.resolve("PLAN.md")), log, clock);
            com.algebra.lusql.harness.skills.StageGateSkill.Result result = skill.run(args[2]);
            if (result.ok()) {
                out.println(result.message());
                return 0;
            }
            err.println(result.message());
            return 1;
        } catch (HarnessException | IOException e) {
            err.println("error: " + e.getMessage());
            return 1;
        }
    }

    /** Runs one Stage through the orchestrator and prints its Stage report. Never approves. */
    private static int stage(String[] args, Path root, PrintStream out, PrintStream err, ServicesFactory services) {
        if (args.length != 2 || args[1].startsWith("--")) {
            err.println("error: --stage needs exactly one ID, for example --stage P2.S1");
            return 2;
        }
        try {
            StageRunner.Summary summary = new StageRunner(root, services.create(root)).run(args[1]);
            out.println(summary.report());
            out.println("Trace: " + root.relativize(summary.tracePath()).toString().replace('\\', '/'));
            out.println("Stage report file: " + root.relativize(summary.reportPath()).toString().replace('\\', '/'));
            out.println("Outcome: " + summary.result().outcome());
            return summary.result().outcome().isGreen() ? 0 : 1;
        } catch (HarnessException | IOException e) {
            err.println("error: " + e.getMessage());
            return 1;
        }
    }}
