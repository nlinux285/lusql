package com.algebra.lusql.harness.compare;

import com.algebra.lusql.harness.agents.ClaudeCliModel;
import com.algebra.lusql.harness.agents.FakeModel;
import com.algebra.lusql.harness.agents.ModelAdapter;
import com.algebra.lusql.harness.contract.ModelTier;

import java.io.IOException;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Duration;
import java.util.List;
import java.util.function.Supplier;

/**
 * The command --routing-compare. Without --real it runs a free demo with a scripted fake model
 * and writes no file. With --real it asks the real models through claude -p, prints the tables
 * and writes docs/routing.md.
 */
public final class RoutingCompareCommand {

    private RoutingCompareCommand() {
    }

    /**
     * Runs the command with the real model made by claude -p when --real is given.
     *
     * @param args the arguments, args[0] is --routing-compare
     * @param root the project root folder
     * @param out where the tables are printed
     * @param err where errors are printed
     * @param clock the clock used to measure time
     * @return 0 on success, 1 on a failure, 2 on a bad argument
     */
    public static int run(String[] args, Path root, PrintStream out, PrintStream err, Clock clock) {
        return run(args, root, out, err, clock, RoutingCompareCommand::realModel);
    }

    /**
     * Makes the real model that runs claude -p in a new temporary folder.
     *
     * @return the real model
     */
    private static ModelAdapter realModel() {
        try {
            Path dir = Files.createTempDirectory("lusql-routing-");
            return ClaudeCliModel.standard(dir, Duration.ofSeconds(120));
        } catch (IOException e) {
            throw new IllegalStateException("cannot create a temporary folder: " + e.getMessage(), e);
        }
    }

    /**
     * Runs the command with a given supplier for the real model.
     *
     * @param args the arguments, args[0] is --routing-compare
     * @param root the project root folder
     * @param out where the tables are printed
     * @param err where errors are printed
     * @param clock the clock used to measure time
     * @param real makes the real model when --real is given
     * @return 0 on success, 1 on a failure, 2 on a bad argument
     */
    public static int run(String[] args, Path root, PrintStream out, PrintStream err, Clock clock,
            Supplier<ModelAdapter> real) {
        boolean useReal;
        if (args.length == 1) {
            useReal = false;
        } else if (args.length == 2 && "--real".equals(args[1])) {
            useReal = true;
        } else {
            err.println("error: --routing-compare takes no argument or --real");
            return 2;
        }
        List<CompareTask> tasks = CompareTask.standard();
        List<ModelTier> tiers = RoutingCompare.tierOrder();

        if (!useReal) {
            FakeModel fake = new FakeModel();
            for (ModelTier tier : tiers) {
                for (int i = 0; i < tasks.size(); i++) {
                    String answer = (tier == ModelTier.LIGHT && i == 1) ? "wrong" : tasks.get(i).expected();
                    fake.reply(answer, 10, 5);
                }
            }
            List<RoutingCompare.Row> rows = RoutingCompare.run(fake, tasks, tiers, clock);
            out.print(RoutingCompareReport.markdown(rows));
            out.println("(demo numbers from a scripted fake model: not real results)");
            return 0;
        }

        ModelAdapter model;
        try {
            model = real.get();
        } catch (IllegalStateException e) {
            err.println("error: " + e.getMessage());
            return 1;
        }
        List<RoutingCompare.Row> rows = RoutingCompare.run(model, tasks, tiers, clock);
        boolean anyAnswer = rows.stream().anyMatch(r -> r.error() == null);
        if (!anyAnswer) {
            String first = rows.isEmpty() ? "no calls were made" : rows.get(0).error();
            err.println("error: no model answered: " + first);
            return 1;
        }
        String markdown = RoutingCompareReport.markdown(rows);
        StringBuilder text = new StringBuilder();
        text.append("# Routing comparison on real models\n");
        text.append("\n");
        text.append("Measured on ").append(clock.instant())
                .append(" with claude -p, tools off, 5 toy tasks, one answer per task and tier.")
                .append(" These are single measurements, not averages.\n");
        text.append("\n");
        text.append(markdown);
        try {
            Path docs = root.resolve("docs");
            Files.createDirectories(docs);
            Files.writeString(docs.resolve("routing.md"), text.toString(), StandardCharsets.UTF_8);
        } catch (IOException e) {
            err.println("error: " + e.getMessage());
            return 1;
        }
        out.print(markdown);
        out.println("Written to docs/routing.md");
        return 0;
    }
}
