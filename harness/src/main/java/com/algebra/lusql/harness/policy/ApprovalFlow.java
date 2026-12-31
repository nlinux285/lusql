package com.algebra.lusql.harness.policy;

import java.util.Objects;
import java.util.concurrent.CancellationException;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

/**
 * Asks a human (via {@link Approver}) for risky actions and runs an effect only when allowed.
 * Keeps no state between calls: every question runs on its own short-lived daemon thread.
 */
public final class ApprovalFlow {

    public enum Answer { APPROVED, DENIED, TIMED_OUT, CANCELLED }

    public interface Approver {
        Answer ask(ProposedAction action, ActionClass actionClass);
    }

    public record Result(boolean allowed, boolean stop, ActionClass actionClass, String reason) { }

    private final PolicyEngine engine;
    private final Approver approver;
    private final long timeoutMillis;

    public ApprovalFlow(PolicyEngine engine, Approver approver, long timeoutMillis) {
        this.engine = Objects.requireNonNull(engine, "engine");
        this.approver = Objects.requireNonNull(approver, "approver");
        if (timeoutMillis <= 0) {
            throw new IllegalArgumentException("timeoutMillis must be positive");
        }
        this.timeoutMillis = timeoutMillis;
    }

    public Result decide(ProposedAction a) {
        ActionClass c = engine.classify(a);
        return switch (c) {
            case AUTO -> new Result(true, false, c, "allowed automatically by policy");
            case DENY -> new Result(false, false, c, "denied by policy");
            case APPROVE, ESCALATE -> ask(a, c);
        };
    }

    public Result execute(ProposedAction a, Runnable effect) {
        Result r = decide(a);
        if (r.allowed() && effect != null) {
            effect.run();
        }
        return r;
    }

    private Result ask(ProposedAction a, ActionClass c) {
        ExecutorService ex = Executors.newSingleThreadExecutor(r -> {
            Thread t = new Thread(r, "approval-ask");
            t.setDaemon(true);
            return t;
        });
        Future<Answer> f = null;
        try {
            f = ex.submit(() -> approver.ask(a, c));
            Answer ans = f.get(timeoutMillis, TimeUnit.MILLISECONDS);
            if (ans == null) {
                return new Result(false, true, c, "approver gave no answer, safe stop");
            }
            return switch (ans) {
                case APPROVED -> new Result(true, false, c, "approved by human");
                case DENIED -> new Result(false, false, c, "denied by human");
                case TIMED_OUT -> new Result(false, true, c, "approval timed out, safe stop");
                case CANCELLED -> new Result(false, true, c, "approval cancelled, safe stop");
            };
        } catch (TimeoutException e) {
            f.cancel(true);
            return new Result(false, true, c, "no answer within timeout, safe stop");
        } catch (InterruptedException e) {
            if (f != null) {
                f.cancel(true);
            }
            Thread.currentThread().interrupt();
            return new Result(false, true, c, "wait interrupted, safe stop");
        } catch (ExecutionException | CancellationException e) {
            return new Result(false, true, c, "approver failed, safe stop");
        } catch (RuntimeException e) {
            return new Result(false, true, c, "approval could not run, safe stop");
        } finally {
            ex.shutdownNow();
        }
    }
}
