package com.algebra.lusql.harness.orchestrator;

import com.algebra.lusql.harness.approval.ApprovalStore;
import com.algebra.lusql.harness.approval.StartGuard;
import com.algebra.lusql.harness.contract.StageContract;
import com.algebra.lusql.harness.gate.BoundedFix;
import com.algebra.lusql.harness.gate.DisputeStore;
import com.algebra.lusql.harness.gate.StageOutcome;
import com.algebra.lusql.harness.gate.StageResult;
import com.algebra.lusql.harness.gate.TestLock;
import com.algebra.lusql.harness.io.Sha256;
import com.algebra.lusql.harness.log.LogEntry;
import com.algebra.lusql.harness.log.LogWriter;
import com.algebra.lusql.harness.memory.Checkpoint;
import com.algebra.lusql.harness.memory.CheckpointStore;
import com.algebra.lusql.harness.memory.ResumePlanner;
import com.algebra.lusql.harness.plan.PlanFile;
import com.algebra.lusql.harness.report.StageReport;
import com.algebra.lusql.harness.review.Reviewer;
import com.algebra.lusql.harness.runtime.LoopLimits;
import com.algebra.lusql.harness.state.RunStateStore;
import com.algebra.lusql.harness.trace.TraceEvent;
import com.algebra.lusql.harness.trace.TraceReader;
import com.algebra.lusql.harness.trace.TraceWriter;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * Runs one Stage from start to finish: the Stage form is read, the start guard checks that the order
 * is respected, the gated run happens with a trace and an independent reviewer, and the Stage report is
 * written. The human approves afterwards with {@code --approve}; this class never does.
 */
public final class StageRunner {

    /** What a finished run hands back. */
    public record Summary(StageResult result, Path tracePath, Path reportPath, String report) {
    }

    private final Path root;
    private final HarnessServices services;

    public StageRunner(Path root, HarnessServices services) {
        this.root = root;
        this.services = services;
    }

    public Summary run(String stageId) throws IOException {
        StageContract contract = StageContract.load(root.resolve("contracts").resolve(stageId + ".json"));
        Path state = root.resolve("state");
        RunStateStore stateStore = new RunStateStore(state.resolve("run.json"));
        new StartGuard(new ApprovalStore(state.resolve("approvals.json"))).check(contract, stateStore.load());
        com.algebra.lusql.harness.agents.AgentRegistry.enforce(root, contract);

        String runId = services.runIds().get();
        Path tracePath = root.resolve("traces").resolve(runId + ".jsonl");
        Path reportPath = root.resolve("reports").resolve(contract.id() + "-" + runId + ".md");
        TraceWriter trace = new TraceWriter(tracePath, runId, services.clock());
        LogWriter log = new LogWriter(root.resolve("LOG.md"), state.resolve("log.checkpoint.json"), services.clock());

        TraceWriter.Span top = trace.open(null, "stage", contract.agent(), contract.model().label());

        // Resume check: the gated run of the Stage is its one Task. This check only REPORTS what the durable
        // memory says; a STALE or CONFLICT result does not stop the run (the run starts its write phase again).
        String taskId = stageId + ".T1";
        try {
            CheckpointStore store = new CheckpointStore(root.resolve("state").resolve("checkpoints"));
            String planHash = planHash(stageId);
            Optional<Checkpoint> old = store.load(taskId);
            Map<String, String> currentFileHashes = new LinkedHashMap<>();
            if (old.isPresent() && old.get().fileHashes() != null) {
                currentFileHashes = hashFiles(old.get().fileHashes().keySet());
            }
            var resume = ResumePlanner.resume(store, stageId, List.of(taskId), planHash, currentFileHashes);
            String text = resume.kind().name();
            if (resume.problems() != null && !resume.problems().isEmpty()) {
                text = text + ": " + String.join("; ", resume.problems());
            }
            trace.event(top, "resume", "controller", "none", text, 0, 0.0, 0);
        } catch (RuntimeException | IOException e) {
            trace.event(top, "resume", "controller", "none", "resume check failed: " + e.getMessage(), 0, 0.0, 0);
        }

        BoundedFix fix = new BoundedFix(root, services.writer(), services.shell(), services.commands(), TestLock.standard(),
                stateStore, log, new DisputeStore(state.resolve("dispute.json")), services.clock(),
                new Reviewer(services.reviewer(), services.reviewTier(), root), trace);
        StageResult result = fix.run(contract, LoopLimits.forStage(contract), top);
        top.close(result.outcome() + ": " + result.message());

        // Save the checkpoint of the Task; a failed save must never break the run.
        try {
            CheckpointStore store = new CheckpointStore(root.resolve("state").resolve("checkpoints"));
            List<String> files = new ArrayList<>(result.filesWritten());
            store.save(new Checkpoint(stageId, taskId, result.outcome() == StageOutcome.GREEN ? "pass" : "fail",
                    files, planHash(stageId), hashFiles(files), "harness", services.clock().instant(),
                    result.message()));
        } catch (RuntimeException | IOException e) {
            // ignored on purpose: the checkpoint is a help for later runs, not part of this run's outcome
        }

        List<TraceEvent> events = TraceReader.read(tracePath);
        TraceReader.requireValid(events);
        TraceEvent rootEvent = TraceReader.root(events);

        String report = StageReport.render(contract, result, result.filesWritten(), rootEvent,
                root.relativize(tracePath).toString().replace('\\', '/'), nextStage(contract.id()));
        Files.createDirectories(reportPath.getParent());
        Files.write(reportPath, report.getBytes(StandardCharsets.UTF_8));

        log.append(new LogEntry(contract.id(), "orchestrator / none",
                "Evidence for the run above: trace " + root.relativize(tracePath).toString().replace('\\', '/')
                        + ", Stage report " + root.relativize(reportPath).toString().replace('\\', '/')
                        + String.format(java.util.Locale.ROOT, ". Totals from the trace: %d tokens, $%.4f.",
                                rootEvent.tokens(), rootEvent.costUsd()),
                List.of(), "see the run entry above", result.attemptsUsed(),
                "Nothing is approved by this entry; only the human approves a Stage."));
        return new Summary(result, tracePath, reportPath, report);
    }

    private String planHash(String stageId) throws IOException {
        return Sha256.hex(Files.readAllBytes(root.resolve("contracts").resolve(stageId + ".json")));
    }

    private Map<String, String> hashFiles(Collection<String> paths) throws IOException {
        Map<String, String> hashes = new LinkedHashMap<>();
        for (String p : paths) {
            Path file = root.resolve(p);
            if (Files.isRegularFile(file)) {
                hashes.put(p, Sha256.hex(Files.readAllBytes(file)));
            }
        }
        return hashes;
    }

    private String nextStage(String id) {
        try {
            List<String> ids = new PlanFile(root.resolve("PLAN.md")).stageIds();
            int at = ids.indexOf(id);
            return at >= 0 && at + 1 < ids.size() ? ids.get(at + 1) : null;
        } catch (IOException | RuntimeException e) {
            return null;
        }
    }
}
