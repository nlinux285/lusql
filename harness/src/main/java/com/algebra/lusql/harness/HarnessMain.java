package com.algebra.lusql.harness;

import com.algebra.lusql.harness.approval.HarnessCli;
import java.nio.file.Path;
import java.time.Clock;

/** Entry point of the harness: {@code .\gradlew.bat :harness:run --args="--approve P1.S3"}. */
public final class HarnessMain {

    private HarnessMain() {
    }

    public static void main(String[] args) {
        int code = HarnessCli.run(args, Path.of("").toAbsolutePath(), System.out, System.err, Clock.systemDefaultZone());
        System.exit(code);
    }
}
