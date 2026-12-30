package com.algebra.lusql.harness.agents;

import com.algebra.lusql.harness.contract.ModelTier;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParseException;
import com.google.gson.JsonParser;
import java.io.IOException;
import java.nio.file.Path;
import java.time.Duration;
import java.util.EnumMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * The real model plug: runs {@code claude -p} (Claude Code in print mode) with the existing Claude
 * Code login, so no API key is needed. The prompt goes in through standard input. Claude Code's own
 * tools are switched off ({@code --tools ""}): the controller carries out every action itself.
 * The answer is read from the JSON that {@code --output-format json} prints.
 */
public final class ClaudeCliModel implements ModelAdapter {

    /** The tier to model mapping agreed in the plan (Q6). */
    public static Map<ModelTier, String> defaultModels() {
        Map<ModelTier, String> models = new EnumMap<>(ModelTier.class);
        models.put(ModelTier.STRONG, "claude-opus-5-5");
        models.put(ModelTier.MID, "claude-sonnet-5-5");
        models.put(ModelTier.LIGHT, "claude-haiku-5-5");
        return models;
    }

    private final ProcessRunner runner;
    private final String program;
    private final Path workDir;
    private final Duration timeout;
    private final Map<ModelTier, String> models;

    public ClaudeCliModel(ProcessRunner runner, String program, Path workDir, Duration timeout,
            Map<ModelTier, String> models) {
        this.runner = runner;
        this.program = program;
        this.workDir = workDir;
        this.timeout = timeout;
        this.models = new EnumMap<>(models);
    }

    /** A model that uses the real {@code claude} program from the PATH and the default mapping. */
    public static ClaudeCliModel standard(Path workDir, Duration timeout) {
        return new ClaudeCliModel(new SystemProcessRunner(), "claude", workDir, timeout, defaultModels());
    }

    /** The exact command used for one tier (the prompt is sent separately, through standard input). */
    public List<String> command(ModelTier tier) {
        String model = models.get(tier);
        if (model == null) {
            throw new IllegalArgumentException("no model is configured for tier " + tier.label());
        }
        return List.of(program, "-p", "--model", model, "--output-format", "json", "--tools", "",
                "--no-session-persistence");
    }

    @Override
    public ModelReply ask(ModelTier tier, String prompt) throws ModelFailureException {
        ProcessRunner.ProcessResult result;
        try {
            result = runner.run(command(tier), workDir, prompt, timeout);
        } catch (IOException e) {
            throw ModelFailureException.fatal("could not start '" + program + "': " + e.getMessage(), e);
        }
        if (result.timedOut()) {
            throw ModelFailureException.retriable("claude did not answer within " + timeout.toSeconds() + " seconds");
        }
        if (result.exitCode() != 0) {
            String detail = firstLine(result.stderr().isBlank() ? result.stdout() : result.stderr());
            String message = "claude exited with code " + result.exitCode() + ": " + detail;
            throw looksTemporary(detail) ? ModelFailureException.retriable(message) : ModelFailureException.fatal(message);
        }
        return parse(result.stdout());
    }

    /** Turns the JSON printed by {@code claude -p --output-format json} into a reply. */
    static ModelReply parse(String stdout) throws ModelFailureException {
        JsonObject root;
        try {
            JsonElement element = JsonParser.parseString(stdout.strip());
            if (!element.isJsonObject()) {
                throw ModelFailureException.fatal("claude printed something that is not a JSON object");
            }
            root = element.getAsJsonObject();
        } catch (JsonParseException e) {
            throw ModelFailureException.fatal("claude printed output that is not JSON: " + firstLine(stdout));
        }
        String text = textOf(root, "result");
        if (isTrue(root, "is_error")) {
            String message = "claude reported an error: " + firstLine(text == null ? "(no details)" : text);
            boolean temporary = temporaryStatus(root) || looksTemporary(text == null ? "" : text);
            throw temporary ? ModelFailureException.retriable(message) : ModelFailureException.fatal(message);
        }
        if (text == null) {
            throw ModelFailureException.fatal("claude's JSON has no 'result' text");
        }
        JsonObject usage = root.has("usage") && root.get("usage").isJsonObject() ? root.getAsJsonObject("usage") : new JsonObject();
        int input = number(usage, "input_tokens") + number(usage, "cache_creation_input_tokens")
                + number(usage, "cache_read_input_tokens");
        int output = number(usage, "output_tokens");
        double cost = root.has("total_cost_usd") && root.get("total_cost_usd").isJsonPrimitive()
                && root.get("total_cost_usd").getAsJsonPrimitive().isNumber()
                        ? Math.max(0.0, root.get("total_cost_usd").getAsDouble()) : 0.0;
        return new ModelReply(text, input, output, cost);
    }

    private static String textOf(JsonObject object, String key) {
        JsonElement element = object.get(key);
        return element != null && element.isJsonPrimitive() && element.getAsJsonPrimitive().isString()
                ? element.getAsString() : null;
    }

    private static boolean isTrue(JsonObject object, String key) {
        JsonElement element = object.get(key);
        return element != null && element.isJsonPrimitive() && element.getAsJsonPrimitive().isBoolean()
                && element.getAsBoolean();
    }

    private static int number(JsonObject object, String key) {
        JsonElement element = object.get(key);
        if (element == null || !element.isJsonPrimitive() || !element.getAsJsonPrimitive().isNumber()) {
            return 0;
        }
        return (int) Math.max(0, Math.min(Integer.MAX_VALUE, element.getAsLong()));
    }

    private static boolean temporaryStatus(JsonObject root) {
        JsonElement status = root.get("api_error_status");
        if (status == null || !status.isJsonPrimitive() || !status.getAsJsonPrimitive().isNumber()) {
            return false;
        }
        int code = status.getAsInt();
        return code == 408 || code == 429 || code >= 500;
    }

    /** Words that mean "busy or offline right now", as opposed to "your setup is wrong". */
    private static boolean looksTemporary(String text) {
        String lower = text.toLowerCase(Locale.ROOT);
        return lower.contains("overloaded") || lower.contains("rate limit") || lower.contains("timed out")
                || lower.contains("timeout") || lower.contains("temporarily") || lower.contains("connection")
                || lower.contains("529") || lower.contains("503") || lower.contains("502");
    }

    private static String firstLine(String text) {
        String stripped = text.strip();
        int end = stripped.indexOf('\n');
        String line = end < 0 ? stripped : stripped.substring(0, end).strip();
        return line.length() > 300 ? line.substring(0, 300) + "..." : line;
    }
}
