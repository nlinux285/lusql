package com.algebra.lusql.harness.orchestrator;

import com.algebra.lusql.harness.agents.FakeModel;
import com.algebra.lusql.harness.agents.SystemProcessRunner;
import com.algebra.lusql.harness.contract.ModelTier;
import com.algebra.lusql.harness.gate.GateCommands;
import com.algebra.lusql.harness.runtime.CommandTestRunner;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.util.Locale;

/**
 * The practice run. A toy Stage ("create src/main/hello.txt that says hi") is run end to end with a fake
 * model in a throw-away folder: the writer first writes a wrong answer, the green gate turns red, one fix
 * attempt corrects it, the independent reviewer says yes, and a trace and a Stage report are written.
 * It uses the real shell and the real gate, but never the network and never the real project.
 */
public final class DryRun {

    public static final String STAGE_ID = "P0.S1";

    private DryRun() {
    }

    /** Sets up the toy project in {@code dir} (an empty folder) and runs the toy Stage. */
    public static StageRunner.Summary run(Path dir) throws IOException {
        return new StageRunner(dir, prepare(dir)).run(STAGE_ID);
    }

    /** Writes the toy project into {@code dir} and returns the fake services that run it. */
    public static HarnessServices prepare(Path dir) throws IOException {
        String check = String.join("\n",
                "import java.nio.file.*;",
                "public class Check {",
                "    public static void main(String[] args) throws Exception {",
                "        String text = Files.readString(Path.of(\"src/main/hello.txt\")).strip();",
                "        if (!text.equals(\"hi\")) {",
                "            System.out.println(\"expected hi but found \" + text);",
                "            System.exit(1);",
                "        }",
                "        System.out.println(\"ok\");",
                "    }",
                "}",
                "");
        write(dir.resolve("PLAN.md"), String.join("\n",
                "## Phase 0: toy",
                "| ID | Task | Resources | Status |",
                "|----|------|-----------|--------|",
                "| P0.S1.T1 | Create hello.txt | none | todo |",
                ""));
        write(dir.resolve("LOG.md"), "# LOG\n\n");

        String testCommand = javaCommand() + " src/test/Check.java";
        JsonObject contract = new JsonObject();
        contract.addProperty("id", STAGE_ID);
        contract.addProperty("goal", "Create src/main/hello.txt that contains the word hi.");
        contract.addProperty("agent", "toy-agent");
        contract.addProperty("model", "mid");
        JsonArray allowed = new JsonArray();
        allowed.add("src/main/**");
        allowed.add("src/test/**");
        contract.add("allowedFiles", allowed);
        contract.addProperty("interface", "A file src/main/hello.txt with the text hi.");
        contract.add("dependsOn", new JsonArray());
        contract.addProperty("testCommand", testCommand);
        contract.addProperty("outOfScope", "Everything else.");
        contract.addProperty("maxAttempts", 3);
        contract.addProperty("timeLimitMinutes", 5);
        write(dir.resolve("contracts").resolve(STAGE_ID + ".json"), contract.toString());

        FakeModel writer = new FakeModel()
                .reply(action("write_file", "path", "src/main/hello.txt", "content", "hello"))
                .reply(action("write_file", "path", "src/test/Check.java", "content", check))
                .reply("{\"action\":\"done\",\"summary\":\"wrote hello.txt and its test\"}")
                .reply(action("read_file", "path", "src/main/hello.txt"))
                .reply(action("write_file", "path", "src/main/hello.txt", "content", "hi"))
                .reply("{\"action\":\"done\",\"summary\":\"fixed the word\"}");
        FakeModel reviewer = new FakeModel()
                .reply("{\"verdict\":\"yes\",\"reason\":\"hello.txt says hi and the test checks exactly that\"}");

        String stamp = "dry-run";
        HarnessServices services = new HarnessServices(writer, reviewer, ModelTier.MID,
                new CommandTestRunner(new SystemProcessRunner(), dir), new GateCommands("exit 0", testCommand),
                Clock.systemUTC(), () -> stamp);
        return services;
    }

    private static String javaCommand() {
        Path java = Path.of(System.getProperty("java.home"), "bin",
                System.getProperty("os.name", "").toLowerCase(Locale.ROOT).contains("win") ? "java.exe" : "java");
        return System.getProperty("os.name", "").toLowerCase(Locale.ROOT).contains("win")
                ? "& '" + java + "'" : "'" + java + "'";
    }

    private static String action(String name, String... pairs) {
        JsonObject answer = new JsonObject();
        answer.addProperty("action", name);
        for (int i = 0; i < pairs.length; i += 2) {
            answer.addProperty(pairs[i], pairs[i + 1]);
        }
        return answer.toString();
    }

    private static void write(Path file, String text) throws IOException {
        Files.createDirectories(file.getParent());
        Files.write(file, text.getBytes(StandardCharsets.UTF_8));
    }
}
