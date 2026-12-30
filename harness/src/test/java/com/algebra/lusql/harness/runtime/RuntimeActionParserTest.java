package com.algebra.lusql.harness.runtime;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/** P1.S2.T3: an unreadable or unknown answer is a fatal failure, never guessed at. */
class RuntimeActionParserTest {

    @Test
    void theFourActionsAreRecognised() {
        assertEquals(new Action.ReadFile("a/b.txt"), ActionParser.parse("{\"action\":\"read_file\",\"path\":\"a/b.txt\"}"));
        assertEquals(new Action.WriteFile("a.txt", "hi\nthere"),
                ActionParser.parse("{\"action\":\"write_file\",\"path\":\"a.txt\",\"content\":\"hi\\nthere\"}"));
        assertEquals(new Action.RunTest(), ActionParser.parse("{\"action\":\"run_test\"}"));
        assertEquals(new Action.Done("all good"), ActionParser.parse("{\"action\":\"done\",\"summary\":\"all good\"}"));
    }

    @Test
    void surroundingWhitespaceAndOneCodeFenceAreTolerated() {
        assertEquals(new Action.RunTest(), ActionParser.parse("  \n{\"action\":\"run_test\"}\n\n"));
        assertEquals(new Action.RunTest(), ActionParser.parse("```json\n{\"action\":\"run_test\"}\n```"));
        assertEquals(new Action.RunTest(), ActionParser.parse("```\n{\"action\":\"run_test\"}\n```"));
    }

    @ParameterizedTest
    @ValueSource(strings = {"banana", "", "   ", "I will read the file now.", "[]", "42", "null", "{", "```json\n{\"action\":\"run_test\"}",
            "Sure! {\"action\":\"run_test\"}", "{\"action\":\"run_test\"} and then more"})
    void anAnswerThatIsNotOneJsonObjectIsRejected(String answer) {
        assertThrows(ActionException.class, () -> ActionParser.parse(answer));
    }

    @Test
    void aNullAnswerIsRejected() {
        assertThrows(ActionException.class, () -> ActionParser.parse(null));
    }

    @Test
    void anUnknownActionIsRejectedAndTheAllowedOnesAreListed() {
        ActionException error = assertThrows(ActionException.class,
                () -> ActionParser.parse("{\"action\":\"delete_everything\"}"));
        assertTrue(error.getMessage().contains("delete_everything"));
        assertTrue(error.getMessage().contains("read_file"));
    }

    @Test
    void missingWrongTypedAndExtraFieldsAreRejected() {
        assertThrows(ActionException.class, () -> ActionParser.parse("{}"));
        assertThrows(ActionException.class, () -> ActionParser.parse("{\"action\":\"read_file\"}"));
        assertThrows(ActionException.class, () -> ActionParser.parse("{\"action\":\"write_file\",\"path\":\"a\"}"));
        assertThrows(ActionException.class, () -> ActionParser.parse("{\"action\":\"read_file\",\"path\":5}"));
        assertThrows(ActionException.class, () -> ActionParser.parse("{\"action\":7}"));
        assertThrows(ActionException.class, () -> ActionParser.parse("{\"action\":\"done\"}"));
        ActionException extra = assertThrows(ActionException.class,
                () -> ActionParser.parse("{\"action\":\"run_test\",\"command\":\"rm -rf /\"}"));
        assertTrue(extra.getMessage().contains("command"), "the model must not be able to choose the test command");
    }

    @Test
    void describeIsOneShortLineAndDoesNotRepeatFileContents() {
        assertEquals("read_file a.txt", new Action.ReadFile("a.txt").describe());
        assertEquals("write_file a.txt (5 characters)", new Action.WriteFile("a.txt", "hello").describe());
        assertEquals("run_test", new Action.RunTest().describe());
        assertEquals("done: ok", new Action.Done("ok").describe());
    }
}
