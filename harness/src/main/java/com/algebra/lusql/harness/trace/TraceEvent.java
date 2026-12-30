package com.algebra.lusql.harness.trace;

import java.time.Instant;

/**
 * One line of a trace file: who did what, what came back, how long it took and what it cost.
 *
 * @param runId      the run this belongs to (same on every line of a file)
 * @param id         this event's ID within the run, for example {@code e7}
 * @param parentId   the event this one happened inside, or null for the single root
 * @param tool       what was done: {@code stage}, {@code write_phase}, {@code attempt}, {@code read_file},
 *                   {@code write_file}, {@code run_test}, {@code gate}, {@code lock}, {@code review}, ...
 * @param agent      the agent that did it
 * @param model      the model tier it used ({@code strong}, {@code mid}, {@code light}) or {@code none}
 * @param result     a short plain description of what came back
 * @param tokens     tokens used, including everything inside this event
 * @param costUsd    cost in US dollars, including everything inside this event
 * @param durationMs how long it took in milliseconds
 * @param startedAt  when it started
 */
public record TraceEvent(
        String runId,
        String id,
        String parentId,
        String tool,
        String agent,
        String model,
        String result,
        long tokens,
        double costUsd,
        long durationMs,
        Instant startedAt) {
}
