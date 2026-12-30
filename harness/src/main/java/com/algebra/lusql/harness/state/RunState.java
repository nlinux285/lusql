package com.algebra.lusql.harness.state;

import java.time.Instant;
import java.util.Collections;
import java.util.Map;
import java.util.TreeMap;
import java.util.regex.Pattern;

/**
 * The progress of the harness, saved in {@code state/run.json}: "we are at P4.S1, attempt 2".
 *
 * @param phase            the current Phase, for example {@code P4}
 * @param stage            the current Stage, for example {@code P4.S1}, or null when none is running
 * @param attempt          the attempt number (0 = none yet)
 * @param status           where the run is
 * @param testFingerprints SHA-256 fingerprint of every locked test file, by relative path (used from P1.S3)
 * @param updatedAt        when this state was saved
 */
public record RunState(
        String phase,
        String stage,
        int attempt,
        RunStatus status,
        Map<String, String> testFingerprints,
        Instant updatedAt) {

    private static final Pattern PHASE = Pattern.compile("P\\d+");
    private static final Pattern STAGE = Pattern.compile("P\\d+\\.[A-Z]\\d+");
    private static final Pattern SHA256 = Pattern.compile("[0-9a-f]{64}");

    public RunState {
        if (phase == null || !PHASE.matcher(phase).matches()) {
            throw new StateException("run.json: 'phase' must look like P4 but was '" + phase + "'");
        }
        if (stage != null) {
            if (!STAGE.matcher(stage).matches()) {
                throw new StateException("run.json: 'stage' must look like P4.S1 but was '" + stage + "'");
            }
            if (!stage.startsWith(phase + ".")) {
                throw new StateException("run.json: stage " + stage + " does not belong to phase " + phase);
            }
        }
        if (attempt < 0) {
            throw new StateException("run.json: 'attempt' must not be negative but was " + attempt);
        }
        if (status == null) {
            throw new StateException("run.json: 'status' is missing");
        }
        if (updatedAt == null) {
            throw new StateException("run.json: 'updatedAt' is missing");
        }
        if (testFingerprints == null) {
            throw new StateException("run.json: 'testFingerprints' is missing");
        }
        Map<String, String> sorted = new TreeMap<>();
        for (Map.Entry<String, String> entry : testFingerprints.entrySet()) {
            if (entry.getKey() == null || entry.getKey().isBlank()) {
                throw new StateException("run.json: a test fingerprint has an empty file path");
            }
            if (entry.getValue() == null || !SHA256.matcher(entry.getValue()).matches()) {
                throw new StateException("run.json: the fingerprint of '" + entry.getKey()
                        + "' must be 64 lower-case hex characters");
            }
            sorted.put(entry.getKey(), entry.getValue());
        }
        testFingerprints = Collections.unmodifiableMap(sorted);
    }
}
