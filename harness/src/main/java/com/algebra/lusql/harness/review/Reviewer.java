package com.algebra.lusql.harness.review;

import com.algebra.lusql.harness.agents.ModelAdapter;
import com.algebra.lusql.harness.agents.ModelFailureException;
import com.algebra.lusql.harness.agents.ModelReply;
import com.algebra.lusql.harness.contract.ModelTier;
import com.algebra.lusql.harness.contract.StageContract;
import com.algebra.lusql.harness.gate.FinalReview;
import com.algebra.lusql.harness.gate.GateResult;
import com.algebra.lusql.harness.gate.ReviewVerdict;
import com.algebra.lusql.harness.json.JsonFields;
import com.algebra.lusql.harness.runtime.ActionException;
import com.algebra.lusql.harness.runtime.GlobMatcher;
import com.algebra.lusql.harness.runtime.ProjectFiles;
import java.io.IOException;
import java.nio.file.FileVisitResult;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.SimpleFileVisitor;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * The independent reviewer: a second AI with a fresh context. It gets only three things: the Stage
 * goal (with its interface and out-of-scope list), the test, and the changes (the files the first
 * agent wrote). It does not get the first agent's reasoning, summary or history, because the one
 * that wrote the work tends to approve its own work. It answers {@code {"verdict":"yes"|"no","reason":"..."}}.
 *
 * <p>The files written in this run are shown first, in the order they were given. After them come
 * all other existing files that match the Stage's allowed files (sorted), so work left from an
 * earlier run can still be reviewed. Build output and tool folders are skipped. The size limits
 * apply in that order, so the files written in this run are always shown before the rest.
 *
 * <p>The reviewer fails closed: if it cannot answer, or answers in a way that cannot be read, the
 * verdict is "no".
 */
public final class Reviewer implements FinalReview {

    static final int MAX_FILE_CHARS = 24_000;
    static final int MAX_TOTAL_CHARS = 90_000;
    static final int MAX_RETRIES = 2;

    private static final Set<String> SKIPPED_FOLDERS =
            Set.of(".git", ".gradle", "build", "out", ".idea", ".vscode", ".claude", "node_modules");

    private final ModelAdapter model;
    private final ModelTier tier;
    private final ProjectFiles files;
    private final Path root;

    public Reviewer(ModelAdapter model, ModelTier tier, Path root) throws IOException {
        this.model = model;
        this.tier = tier;
        this.files = new ProjectFiles(root, List.of());
        this.root = root.toAbsolutePath().normalize();
    }

    @Override
    public String modelLabel() {
        return tier.label();
    }

    @Override
    public ReviewVerdict review(StageContract contract, Set<String> filesWritten, GateResult gate) {
        String prompt = prompt(contract, filesWritten, gate);
        ModelReply reply = null;
        String failure = null;
        for (int tries = 0; tries <= MAX_RETRIES && reply == null && failure == null; tries++) {
            try {
                reply = model.ask(tier, prompt);
            } catch (ModelFailureException e) {
                if (!e.retriable()) {
                    failure = e.getMessage();
                } else if (tries == MAX_RETRIES) {
                    failure = "the reviewer kept failing: " + e.getMessage();
                }
            }
        }
        if (reply == null) {
            return new ReviewVerdict(false, "the reviewer could not answer, so the result is not approved: " + failure, 0, 0);
        }
        return parse(reply);
    }

    /** The text sent to the reviewer. Public so tests can check what the reviewer is (not) shown. */
    public String prompt(StageContract contract, Set<String> filesWritten, GateResult gate) {
        StringBuilder text = new StringBuilder();
        text.append("You are an independent reviewer. You did not write this work and you know nothing about how it was ")
                .append("done. Judge only what is shown here.\n\n");
        text.append("STAGE GOAL: ").append(contract.goal()).append("\n\n");
        text.append("INTERFACE THAT WAS REQUESTED: ").append(contract.interfaceSpec()).append("\n\n");
        text.append("OUT OF SCOPE (must not have been touched): ").append(contract.outOfScope()).append("\n\n");
        text.append("THE TEST: it is run with: ").append(contract.testCommand()).append("\n");
        text.append("Result of the controller's gate: ").append(gate.summary()).append("\n\n");
        text.append("THE CHANGES (files written for this Stage):\n");
        List<String> written = new ArrayList<>(new LinkedHashSet<>(filesWritten));
        Set<String> seen = new HashSet<>(written);
        List<String> others = new ArrayList<>();
        for (String path : otherMatchingFiles(contract)) {
            if (seen.add(path)) {
                others.add(path);
            }
        }
        int used = 0;
        for (String path : written) {
            used = appendFile(text, path, used);
        }
        if (written.isEmpty()) {
            text.append("(no files were written)\n");
        }
        if (!others.isEmpty()) {
            text.append("\nOTHER EXISTING FILES THAT MATCH THE ALLOWED FILES (for example written in an earlier run):\n");
            for (String path : others) {
                used = appendFile(text, path, used);
            }
        }
        text.append("\nQuestion: does this work meet the goal, stay inside the interface and the scope, and are the tests ")
                .append("real (not weakened, trivial or disabled)?\n");
        text.append("Answer with exactly ONE JSON object and nothing else: ")
                .append("{\"verdict\":\"yes\" or \"no\",\"reason\":\"one or two sentences\"}\n");
        return text.toString();
    }

    private int appendFile(StringBuilder text, String path, int used) {
        String content;
        try {
            content = files.read(path);
        } catch (IOException | ActionException e) {
            content = "(could not be read: " + e.getMessage() + ")";
        }
        if (content.length() > MAX_FILE_CHARS) {
            content = content.substring(0, MAX_FILE_CHARS) + "\n[cut off]";
        }
        if (used + content.length() > MAX_TOTAL_CHARS) {
            text.append("--- ").append(path).append(" (not shown: size limit reached)\n");
            return used;
        }
        text.append("--- ").append(path).append(" ---\n").append(content).append("\n");
        return used + content.length();
    }

    private List<String> otherMatchingFiles(StageContract contract) {
        List<String> found = new ArrayList<>();
        if (!Files.isDirectory(root)) {
            return found;
        }
        try {
            Files.walkFileTree(root, new SimpleFileVisitor<Path>() {
                @Override
                public FileVisitResult preVisitDirectory(Path dir, BasicFileAttributes attrs) {
                    if (!dir.equals(root) && dir.getFileName() != null
                            && SKIPPED_FOLDERS.contains(dir.getFileName().toString())) {
                        return FileVisitResult.SKIP_SUBTREE;
                    }
                    return FileVisitResult.CONTINUE;
                }

                @Override
                public FileVisitResult visitFile(Path file, BasicFileAttributes attrs) {
                    if (attrs.isRegularFile()) {
                        String relative = root.relativize(file).toString().replace('\\', '/');
                        for (String glob : contract.allowedFiles()) {
                            if (GlobMatcher.matches(glob, relative)) {
                                found.add(relative);
                                break;
                            }
                        }
                    }
                    return FileVisitResult.CONTINUE;
                }

                @Override
                public FileVisitResult visitFileFailed(Path file, IOException e) {
                    return FileVisitResult.CONTINUE;
                }
            });
        } catch (IOException e) {
            // show what was found so far
        }
        found.sort(null);
        return found;
    }

    private static ReviewVerdict parse(ModelReply reply) {
        String text = reply.text().strip();
        if (text.startsWith("```")) {
            int newline = text.indexOf('\n');
            if (newline >= 0 && text.endsWith("```")) {
                text = text.substring(newline + 1, text.length() - 3).strip();
            }
        }
        try {
            JsonFields fields = JsonFields.parse(text, "reviewer answer", ActionException::new);
            String verdict = fields.string("verdict");
            String reason = fields.string("reason");
            fields.finish();
            if (reason.isBlank()) {
                return unusable(reply, "the reviewer gave no reason");
            }
            return switch (verdict) {
                case "yes" -> new ReviewVerdict(true, reason.strip(), reply.totalTokens(), reply.costUsd());
                case "no" -> new ReviewVerdict(false, reason.strip(), reply.totalTokens(), reply.costUsd());
                default -> unusable(reply, "the verdict must be yes or no but was '" + verdict + "'");
            };
        } catch (ActionException e) {
            return unusable(reply, e.getMessage());
        }
    }

    private static ReviewVerdict unusable(ModelReply reply, String why) {
        return new ReviewVerdict(false, "the reviewer's answer could not be used, so the result is not approved: " + why,
                reply.totalTokens(), reply.costUsd());
    }
}
