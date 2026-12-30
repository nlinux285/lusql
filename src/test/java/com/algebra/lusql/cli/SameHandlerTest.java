package com.algebra.lusql.cli;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.io.IOException;
import java.io.StringReader;
import java.io.StringWriter;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

/** Stage P0.S3: the shell and the script runner are two feeders of the same line handler. */
class SameHandlerTest {

    private static final String SHELL_BANNER = "lusql - a small SQL database\nType .exit to quit.\n";
    private static final String SHELL_PROMPT = "lusql> ";

    private static final String LINES = "hello\nsecond line\n\n   spaced   line\nfinal line\n.exit\nnever reached\n";

    @Test
    void shellAndScriptRunnerProduceTheSameOutputApartFromBannerAndPrompt() throws IOException {
        StringWriter shellOut = new StringWriter();
        new Repl(new StringReader(LINES), shellOut).run();

        StringWriter scriptOut = new StringWriter();
        new ScriptRunner().run(new StringReader(LINES), scriptOut);

        String shellResultsOnly = shellOut.toString().substring(SHELL_BANNER.length()).replace(SHELL_PROMPT, "");
        assertEquals(scriptOut.toString(), shellResultsOnly);
        assertEquals("echo: hello\necho: second line\necho:    spaced   line\necho: final line\n", scriptOut.toString());
    }

    @Test
    void bothFeedersCallTheSameHandlerWithTheSameLines() throws IOException {
        List<String> seenByShell = new ArrayList<>();
        List<String> seenByScript = new ArrayList<>();
        LineHandler echo = new EchoLineHandler();

        new Repl(new StringReader(LINES), new StringWriter(), line -> {
            seenByShell.add(line);
            return echo.handle(line);
        }).run();
        new ScriptRunner(line -> {
            seenByScript.add(line);
            return echo.handle(line);
        }).run(new StringReader(LINES), new StringWriter());

        assertEquals(List.of("hello", "second line", "", "   spaced   line", "final line", ".exit"), seenByShell);
        assertEquals(seenByShell, seenByScript);
    }
}
