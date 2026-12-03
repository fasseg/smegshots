package net.objecthunter.smegshots.jobs;

import java.time.Clock;
import java.time.Duration;
import java.util.function.Supplier;

/**
 * A job that repeats: its next run is listed as waiting, and a run is only kept in the list when it did something or
 * failed, so idle hourly runs do not push real work out of the capped history.
 */
public final class PeriodicJob {

    private final JobRegistry jobs;
    private final Clock clock;
    private final JobKind kind;
    private final String title;
    private JobRegistry.Job next;

    /** {@code firstRunIn} is the delay until the scheduler calls {@link #run} for the first time. */
    public PeriodicJob(final JobRegistry jobs, final Clock clock, final JobKind kind, final String title, final Duration firstRunIn) {
        this.jobs = jobs;
        this.clock = clock;
        this.kind = kind;
        this.title = title;
        this.next = waiting(firstRunIn);
    }

    /**
     * Runs {@code body} as the waiting entry and lists the run after it, due in {@code untilNext}. {@code body} returns
     * the result summary, or null when there was nothing to do; an exception marks the run failed and is thrown on.
     */
    public synchronized void run(final Duration untilNext, final Supplier<String> body) {
        final JobRegistry.Job current = next;
        current.start();
        try {
            final String summary = body.get();
            if (summary == null) {
                current.discard();
            } else {
                current.succeed(summary);
            }
        } catch (final RuntimeException e) {
            current.fail(e);
            throw e;
        } finally {
            next = waiting(untilNext);
        }
    }

    private JobRegistry.Job waiting(final Duration delay) {
        return jobs.scheduleAt(kind, title, clock.instant().plus(delay));
    }
}
