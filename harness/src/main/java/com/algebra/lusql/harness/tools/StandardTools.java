package com.algebra.lusql.harness.tools;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.regex.Pattern;

/**
 * The standard tools: read_file, write_file, run_gradle_test and run_script.
 * There is deliberately no tool that runs an arbitrary command: run_gradle_test only runs the
 * configured Gradle test command with a checked filter, and run_script only runs a script whose
 * name is in a fixed allow-list. Every process is started through a {@link ProcessRunner}.
 */
public final class StandardTools {

    public static final String READ_FILE = "read_file";
    public static final String WRITE_FILE = "write_file";
    public static final String RUN_GRADLE_TEST = "run_gradle_test";
    public static final String RUN_SCRIPT = "run_script";

    /** Maximum size of a file that read_file returns. */
    public static final long MAX_READ_BYTES = 2L * 1024 * 1024;

    /** Maximum length of the content that write_file accepts. */
    public static final int MAX_WRITE_CHARS = 2 * 1024 * 1024;

    /** Maximum length of process output kept in a result. */
    public static final int MAX_OUTPUT_CHARS = 64 * 1024;

    /** Characters allowed in a Gradle test filter (class and method names, wildcards). */
    private static final Pattern FILTER = Pattern.compile("[A-Za-z0-9_.*$#]+");

    /** Characters allowed in a script name. */
    private static final Pattern SCRIPT_NAME = Pattern.compile("[A-Za-z0-9_.-]+");

    private final PathGuard guard;
    private final AgentPolicy policy;
    private final ProcessRunner runner;
    private final List<String> gradleTestCommand;
    private final Map<String, List<String>> scripts;
    private final long timeoutSeconds;

    /**
     * @param guard             path guard of the project root
     * @param policy            policy used for write permissions
     * @param runner            process runner (a fake in tests)
     * @param gradleTestCommand the project's Gradle test command, e.g. ["gradlew.bat", "test"];
     *                          run_gradle_test appends only "--tests" and the checked filter
     * @param scripts           fixed allow-list: script name to the exact command that runs it
     * @param timeoutSeconds    maximum run time of a process
     */
    public StandardTools(PathGuard guard, AgentPolicy policy, ProcessRunner runner,
                         List<String> gradleTestCommand, Map<String, List<String>> scripts, long timeoutSeconds) {
        this.guard = Objects.requireNonNull(guard, "guard");
        this.policy = Objects.requireNonNull(policy, "policy");
        this.runner = Objects.requireNonNull(runner, "runner");
        Objects.requireNonNull(gradleTestCommand, "gradleTestCommand");
        if (gradleTestCommand.isEmpty()) {
            throw new IllegalArgumentException("gradle test command must not be empty");
        }
        this.gradleTestCommand = List.copyOf(gradleTestCommand);
        Map<String, List<String>> copy = new LinkedHashMap<>();
        for (Map.Entry<String, List<String>> e : Objects.requireNonNull(scripts, "scripts").entrySet()) {
            if (e.getKey() == null || !SCRIPT_NAME.matcher(e.getKey()).matches()) {
                throw new IllegalArgumentException("invalid script name: " + e.getKey());
            }
            if (e.getValue() == null || e.getValue().isEmpty()) {
                throw new IllegalArgumentException("script '" + e.getKey() + "' has no command");
            }
            copy.put(e.getKey(), List.copyOf(e.getValue()));
        }
        this.scripts = Collections.unmodifiableMap(copy);
        if (timeoutSeconds <= 0) {
            throw new IllegalArgumentException("timeout must be positive");
        }
        this.timeoutSeconds = timeoutSeconds;
    }

    /** Default Gradle test command of the project for the current operating system. */
    public static List<String> defaultGradleTestCommand() {
        boolean windows = System.getProperty("os.name", "").toLowerCase(Locale.ROOT).contains("win");
        return windows ? List.of("cmd.exe", "/c", "gradlew.bat", "test") : List.of("./gradlew", "test");
    }

    public Map<String, List<String>> scripts() {
        return scripts;
    }

    public List<String> gradleTestCommand() {
        return gradleTestCommand;
    }

    /** Registers all four standard tools. */
    public ToolRegistry registerAll(ToolRegistry registry) {
        return registry.register(readFile())
                .register(writeFile())
                .register(runGradleTest())
                .register(runScript());
    }

    /** Creates a registry with the given policy and all standard tools. */
    public static ToolRegistry standardRegistry(StandardTools tools) {
        return tools.registerAll(new ToolRegistry(tools.policy));
    }

    public Tool readFile() {
        ToolSpec spec = ToolSpec.builder(READ_FILE).required("path", ToolSpec.ArgType.STRING).build();
        return new SimpleTool(spec, (agent, args) -> {
            String rel = (String) args.get("path");
            Path path;
            try {
                path = guard.resolve(rel);
            } catch (PathGuard.PathRefusedException e) {
                return ToolResult.denied(e.getMessage());
            }
            String name = guard.relativeName(path);
            if (isSecret(name)) {
                return ToolResult.denied("reading secrets is not allowed: " + rel);
            }
            if (!Files.isRegularFile(path)) {
                return ToolResult.failed("no such file: " + rel);
            }
            if (Files.size(path) > MAX_READ_BYTES) {
                return ToolResult.failed("file is too large: " + rel);
            }
            return ToolResult.ok(Files.readString(path, StandardCharsets.UTF_8));
        });
    }

    public Tool writeFile() {
        ToolSpec spec = ToolSpec.builder(WRITE_FILE)
                .required("path", ToolSpec.ArgType.STRING)
                .required("content", ToolSpec.ArgType.STRING)
                .build();
        return new SimpleTool(spec, (agent, args) -> {
            String rel = (String) args.get("path");
            String content = (String) args.get("content");
            Path path;
            try {
                path = guard.resolve(rel);
            } catch (PathGuard.PathRefusedException e) {
                return ToolResult.denied(e.getMessage());
            }
            String name = guard.relativeName(path);
            if (isSecret(name)) {
                return ToolResult.denied("writing secrets is not allowed: " + rel);
            }
            if (!policy.mayWrite(agent, name)) {
                return ToolResult.denied("agent '" + agent + "' may not write '" + name + "'");
            }
            if (content.length() > MAX_WRITE_CHARS) {
                return ToolResult.invalidArgs("content is too large");
            }
            if (Files.isDirectory(path)) {
                return ToolResult.failed("path is a directory: " + rel);
            }
            Path parent = path.getParent();
            if (parent != null) {
                Files.createDirectories(parent);
            }
            Files.writeString(path, content, StandardCharsets.UTF_8);
            return ToolResult.ok("wrote " + content.length() + " characters to " + name);
        });
    }

    public Tool runGradleTest() {
        ToolSpec spec = ToolSpec.builder(RUN_GRADLE_TEST).required("filter", ToolSpec.ArgType.STRING).build();
        return new SimpleTool(spec, (agent, args) -> {
            String filter = (String) args.get("filter");
            if (!FILTER.matcher(filter).matches()) {
                return ToolResult.invalidArgs("filter may contain only letters, digits and _ . * $ #: " + filter);
            }
            List<String> command = new ArrayList<>(gradleTestCommand);
            command.add("--tests");
            command.add(filter);
            return runProcess(command);
        });
    }

    public Tool runScript() {
        ToolSpec spec = ToolSpec.builder(RUN_SCRIPT).required("name", ToolSpec.ArgType.STRING).build();
        return new SimpleTool(spec, (agent, args) -> {
            String name = (String) args.get("name");
            List<String> command = scripts.get(name);
            if (command == null) {
                return ToolResult.denied("script is not in the allowed list: " + name
                        + " (allowed: " + String.join(", ", scripts.keySet()) + ")");
            }
            return runProcess(command);
        });
    }

    private ToolResult runProcess(List<String> command) throws Exception {
        ProcessRunner.Outcome outcome = runner.run(List.copyOf(command), guard.root(), timeoutSeconds);
        if (outcome == null) {
            return ToolResult.failed("process runner returned no outcome");
        }
        String text = truncate(outcome.output());
        if (outcome.timedOut()) {
            return ToolResult.failed("timed out after " + timeoutSeconds + " seconds\n" + text);
        }
        if (outcome.exitCode() != 0) {
            return ToolResult.failed("exit code " + outcome.exitCode() + "\n" + text);
        }
        return ToolResult.ok(text);
    }

    private static String truncate(String text) {
        if (text.length() <= MAX_OUTPUT_CHARS) {
            return text;
        }
        return "[output truncated]\n" + text.substring(text.length() - MAX_OUTPUT_CHARS);
    }

    /** True for files that hold secrets (.env files, key stores, credential files). */
    static boolean isSecret(String relativeName) {
        String lower = relativeName.toLowerCase(Locale.ROOT);
        String file = lower.substring(lower.lastIndexOf('/') + 1);
        if (file.equals(".env") || file.startsWith(".env.")) {
            return true;
        }
        if (file.endsWith(".pem") || file.endsWith(".key") || file.endsWith(".p12")
                || file.endsWith(".jks") || file.endsWith(".keystore")) {
            return true;
        }
        if (file.equals("credentials") || file.equals("credentials.json") || file.startsWith("secrets")) {
            return true;
        }
        for (String segment : lower.split("/")) {
            if (segment.equals("secrets") || segment.equals(".ssh") || segment.equals(".git")) {
                return true;
            }
        }
        return false;
    }

    /** Body of a simple tool. */
    @FunctionalInterface
    interface Body {
        ToolResult run(String agentName, Map<String, Object> arguments) throws Exception;
    }

    /** A tool made of a spec and a body. */
    static final class SimpleTool implements Tool {
        private final ToolSpec spec;
        private final Body body;

        SimpleTool(ToolSpec spec, Body body) {
            this.spec = Objects.requireNonNull(spec, "spec");
            this.body = Objects.requireNonNull(body, "body");
        }

        @Override
        public ToolSpec spec() {
            return spec;
        }

        @Override
        public ToolResult run(String agentName, Map<String, Object> arguments) throws Exception {
            return body.run(agentName, arguments);
        }
    }
}
