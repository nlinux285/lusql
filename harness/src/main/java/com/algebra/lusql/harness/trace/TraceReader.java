package com.algebra.lusql.harness.trace;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Reads and checks a trace file. Reading is strict: a bad line is an error, never skipped. */
public final class TraceReader {

    private TraceReader() {
    }

    /** All events, in file order (children appear before the parent that contains them). */
    public static List<TraceEvent> read(Path file) throws IOException {
        List<TraceEvent> events = new ArrayList<>();
        int number = 0;
        for (String line : Files.readAllLines(file, StandardCharsets.UTF_8)) {
            number++;
            if (line.isBlank()) {
                throw new TraceException("trace line " + number + " is empty");
            }
            events.add(TraceWriter.parseLine(line, number));
        }
        return events;
    }

    /**
     * Checks the rules of a trace: one run ID, unique event IDs, exactly one root, and every parent
     * exists. Child events point at their parent, so the whole run forms one tree.
     */
    public static void requireValid(List<TraceEvent> events) {
        if (events.isEmpty()) {
            throw new TraceException("the trace is empty");
        }
        Set<String> ids = new HashSet<>();
        String runId = events.get(0).runId();
        int roots = 0;
        for (TraceEvent event : events) {
            if (!event.runId().equals(runId)) {
                throw new TraceException("the trace mixes runs: " + runId + " and " + event.runId());
            }
            if (!ids.add(event.id())) {
                throw new TraceException("event id " + event.id() + " appears twice");
            }
            if (event.parentId() == null) {
                roots++;
            }
        }
        for (TraceEvent event : events) {
            if (event.parentId() != null && !ids.contains(event.parentId())) {
                throw new TraceException("event " + event.id() + " points at a parent that does not exist: "
                        + event.parentId());
            }
        }
        if (roots != 1) {
            throw new TraceException("a trace needs exactly one root event but has " + roots);
        }
        // No cycles: walking up from any event must reach the root.
        Map<String, String> parentOf = new HashMap<>();
        events.forEach(e -> parentOf.put(e.id(), e.parentId()));
        for (TraceEvent event : events) {
            Set<String> seen = new HashSet<>();
            String current = event.id();
            while (current != null) {
                if (!seen.add(current)) {
                    throw new TraceException("event " + event.id() + " is part of a cycle");
                }
                current = parentOf.get(current);
            }
        }
    }

    /** The root event (the whole run). */
    public static TraceEvent root(List<TraceEvent> events) {
        return events.stream().filter(e -> e.parentId() == null).findFirst()
                .orElseThrow(() -> new TraceException("the trace has no root event"));
    }
}
