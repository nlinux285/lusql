package com.algebra.lusql.harness.agents;

import com.algebra.lusql.harness.contract.ModelTier;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;

/**
 * Manual check of the real adapter: sends one harmless question through {@code claude -p} and prints
 * the answer, the tokens and the cost. Run with {@code .\gradlew.bat :harness:realModelCheck}.
 * Optional argument: the tier (strong, mid or light; default light, the cheapest).
 *
 * <p>The program runs in an empty temporary folder, so Claude Code reads no project files. Exit
 * code 0 means an answer arrived, 1 means it did not.
 */
public final class RealModelCheck {

    private RealModelCheck() {
    }

    public static void main(String[] args) throws IOException {
        ModelTier tier = args.length > 0 ? ModelTier.parse(args[0]) : ModelTier.LIGHT;
        Path workDir = Files.createTempDirectory("lusql-model-check");
        try {
            ClaudeCliModel model = ClaudeCliModel.standard(workDir, Duration.ofSeconds(120));
            System.out.println("Asking the " + tier.label() + " model: command = " + model.command(tier));
            ModelReply reply = model.ask(tier, "Reply with exactly one word: pong");
            System.out.println("Answer:  " + reply.text().strip());
            System.out.println("Tokens:  " + reply.inputTokens() + " in, " + reply.outputTokens() + " out");
            System.out.println("Cost:    " + reply.costUsd() + " USD");
            System.out.println("OK: the real adapter works.");
        } catch (ModelFailureException e) {
            System.out.println("FAILED (" + (e.retriable() ? "temporary" : "hopeless") + "): " + e.getMessage());
            System.exit(1);
        } finally {
            Files.deleteIfExists(workDir);
        }
    }
}
