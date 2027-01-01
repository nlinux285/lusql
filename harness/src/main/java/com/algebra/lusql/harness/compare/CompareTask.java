package com.algebra.lusql.harness.compare;

import java.util.List;

/**
 * One small toy question with the exact answer that counts as correct.
 *
 * @param id short task id such as t1
 * @param prompt the question sent to the model
 * @param expected the exact expected answer (letter case is ignored)
 */
public record CompareTask(String id, String prompt, String expected) {

    /**
     * Checks an answer by an exact comparison. Surrounding white space, one trailing dot and
     * one pair of matching quotes or backticks around the answer are ignored, and so is letter case.
     *
     * @param answer the answer text of the model, may be null
     * @return true when the cleaned answer equals the expected text
     */
    public boolean isCorrect(String answer) {
        if (answer == null) {
            return false;
        }
        String a = answer.strip();
        if (a.endsWith(".")) {
            a = a.substring(0, a.length() - 1);
        }
        if (a.length() >= 2) {
            char first = a.charAt(0);
            char last = a.charAt(a.length() - 1);
            if (first == last && (first == '\'' || first == '"' || first == '`')) {
                a = a.substring(1, a.length() - 1);
            }
        }
        return a.equalsIgnoreCase(expected);
    }

    /**
     * Returns the five standard toy tasks in a fixed order.
     *
     * @return the tasks t1 to t5
     */
    public static List<CompareTask> standard() {
        return List.of(
                new CompareTask("t1", "What is 17 times 23? Reply with only the number.", "391"),
                new CompareTask("t2", "Reverse the word 'stressed'. Reply with only the reversed word.", "desserts"),
                new CompareTask("t3", "How many letters are in the word 'harness'? Reply with only the number.", "7"),
                new CompareTask("t4", "What is the capital of Croatia? Reply with only the city name.", "Zagreb"),
                new CompareTask("t5", "Which is larger, 2 to the power 10 or 10 to the power 3? Reply with only the larger number.", "1024"));
    }
}
