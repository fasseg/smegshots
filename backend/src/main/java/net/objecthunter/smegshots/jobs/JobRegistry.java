package net.objecthunter.smegshots.jobs;

import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Function;
import java.util.function.Supplier;

import net.objecthunter.smegshots.common.Timestamps;
import org.springframework.stereotype.Component;

/**
 * The server's background jobs for the admin page: waiting, running and the most recent finished ones. Kept in memory,
 * so the history starts empty after a restart; at most {@value #MAX_ENTRIES} entries, the oldest finished ones go first.
 */
@Component
public class JobRegistry {

    public static final int MAX_ENTRIES = 100;

    private static final int MAX_MESSAGE_LENGTH = 500;
    private static final Comparator<Job> WAITING_ORDER = Comparator
            .comparing((Job job) -> job.scheduledFor, Comparator.nullsFirst(Comparator.naturalOrder()))
            .thenComparing(job -> job.createdAt);

    private final Clock clock;
    private final List<Job> jobs = new ArrayList<>();

    public JobRegistry(final Clock clock) {
        this.clock = clock;
    }

    /** A job that runs as soon as its worker is free. */
    public Job queue(final JobKind kind, final String title) {
        return add(kind, title, null);
    }

    /** A job that starts at {@code scheduledFor}. */
    public Job scheduleAt(final JobKind kind, final String title, final Instant scheduledFor) {
        return add(kind, title, scheduledFor);
    }

    /**
     * Runs {@code body} as {@code job}: {@code summary} turns its result into the job's message, an exception marks the
     * job failed and is thrown on.
     */
    public <T> T run(final Job job, final Supplier<T> body, final Function<T, String> summary) {
        job.start();
        try {
            final T result = body.get();
            job.succeed(summary.apply(result));
            return result;
        } catch (final RuntimeException e) {
            job.fail(e);
            throw e;
        }
    }

    /** Running jobs, then waiting ones in the order they are due, then finished ones, newest first. */
    public synchronized List<JobDto> list() {
        final List<Job> ordered = new ArrayList<>();
        jobs.stream().filter(job -> job.state == JobState.RUNNING).sorted(Comparator.comparing((Job job) -> job.startedAt)).forEach(ordered::add);
        jobs.stream().filter(job -> job.state == JobState.SCHEDULED).sorted(WAITING_ORDER).forEach(ordered::add);
        jobs.stream().filter(job -> job.state.finished())
                .sorted(Comparator.comparing((Job job) -> job.finishedAt).reversed()).forEach(ordered::add);
        return ordered.stream().limit(MAX_ENTRIES).map(Job::toDto).toList();
    }

    private synchronized Job add(final JobKind kind, final String title, final Instant scheduledFor) {
        final Job job = new Job(kind, title, scheduledFor, Timestamps.now(clock));
        jobs.add(job);
        trim();
        return job;
    }

    /** Drops the oldest finished entries beyond the cap; jobs still waiting or running always stay. */
    private void trim() {
        while (jobs.size() > MAX_ENTRIES) {
            final Optional<Job> oldest = jobs.stream().filter(job -> job.state.finished()).min(Comparator.comparing(job -> job.finishedAt));
            if (oldest.isEmpty()) {
                return;
            }
            jobs.remove(oldest.get());
        }
    }

    static String describe(final Throwable e) {
        final String message = e.getMessage();
        return message == null || message.isBlank() ? e.getClass().getSimpleName() : e.getClass().getSimpleName() + ": " + message;
    }

    private static String shortened(final String message) {
        if (message == null || message.isBlank()) {
            return null;
        }
        return message.length() > MAX_MESSAGE_LENGTH ? message.substring(0, MAX_MESSAGE_LENGTH) + "…" : message;
    }

    /** Handle of one entry; its state only moves forward (waiting, running, finished). */
    public final class Job implements Progress {

        private final UUID id = UUID.randomUUID();
        private final JobKind kind;
        private final String title;
        private final Instant createdAt;
        private final Instant scheduledFor;
        private JobState state = JobState.SCHEDULED;
        private Instant startedAt;
        private Instant finishedAt;
        private Integer done;
        private Integer total;
        private String message;

        private Job(final JobKind kind, final String title, final Instant scheduledFor, final Instant createdAt) {
            this.kind = kind;
            this.title = title;
            this.scheduledFor = scheduledFor;
            this.createdAt = createdAt;
        }

        public void start() {
            synchronized (JobRegistry.this) {
                if (state == JobState.SCHEDULED) {
                    state = JobState.RUNNING;
                    startedAt = Timestamps.now(clock);
                }
            }
        }

        @Override
        public void report(final int doneNow, final Integer totalNow) {
            synchronized (JobRegistry.this) {
                if (!state.finished()) {
                    done = doneNow;
                    total = totalNow;
                }
            }
        }

        public void succeed(final String summary) {
            finish(JobState.SUCCEEDED, summary);
        }

        public void fail(final String error) {
            finish(JobState.FAILED, error);
        }

        public void fail(final Throwable error) {
            finish(JobState.FAILED, describe(error));
        }

        /** Removes a waiting entry that will not run after all. */
        public void discard() {
            synchronized (JobRegistry.this) {
                if (!state.finished()) {
                    jobs.remove(this);
                }
            }
        }

        private void finish(final JobState end, final String text) {
            synchronized (JobRegistry.this) {
                if (state.finished()) {
                    return;
                }
                final Instant now = Timestamps.now(clock);
                if (startedAt == null) {
                    startedAt = now;
                }
                state = end;
                finishedAt = now;
                message = shortened(text);
                trim();
            }
        }

        private JobDto toDto() {
            return new JobDto(id, kind, title, state, createdAt, scheduledFor, startedAt, finishedAt, done, total, message);
        }
    }
}
