package com.algebra.lusql.harness.runtime;

import com.algebra.lusql.harness.json.JsonFields;

/**
 * Turns a model answer into an {@link Action}. The answer must be exactly one JSON object, such as
 * {@code {"action":"read_file","path":"a.txt"}}. One wrapping Markdown code fence is tolerated
 * because models often add it. Nothing else is guessed: prose, a missing field, an unknown field or
 * an unknown action is an {@link ActionException}.
 */
public final class ActionParser {

    private ActionParser() {
    }

    public static Action parse(String answer) {
        if (answer == null || answer.isBlank()) {
            throw new ActionException("the model's answer is empty");
        }
        String text = stripFence(answer.strip());
        JsonFields fields = JsonFields.parse(text, "model answer", ActionException::new);
        String kind = fields.string("action");
        Action action;
        switch (kind) {
            case "read_file" -> action = new Action.ReadFile(fields.string("path"));
            case "write_file" -> action = new Action.WriteFile(fields.string("path"), fields.string("content"));
            case "edit_file" -> action = new Action.EditFile(fields.string("path"), nonBlank(fields.string("old_text"), "old_text"), fields.string("new_text"));
            case "run_test" -> action = new Action.RunTest();
            case "dispute_test" -> action = new Action.DisputeTest(nonBlank(fields.string("test"), "test"), nonBlank(fields.string("reason"), "reason"));
            case "done" -> action = new Action.Done(fields.string("summary"));
            case "blocked" -> action = new Action.Blocked(nonBlank(fields.string("reason"), "reason"));
            default -> throw new ActionException("unknown action '" + kind
                    + "' (allowed: read_file, write_file, edit_file, run_test, dispute_test, blocked, done)");
        }
        fields.finish();
        return action;
    }

    private static String nonBlank(String value, String field) {
        if (value.isBlank()) {
            throw new ActionException("model answer: '" + field + "' must not be empty");
        }
        return value;
    }

    private static String stripFence(String text) {
        if (!text.startsWith("```")) {
            return text;
        }
        int firstNewline = text.indexOf('\n');
        if (firstNewline < 0 || !text.endsWith("```")) {
            return text;
        }
        return text.substring(firstNewline + 1, text.length() - 3).strip();
    }
}
