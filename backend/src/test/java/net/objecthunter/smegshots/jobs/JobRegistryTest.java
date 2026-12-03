package net.objecthunter.smegshots.jobs;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.List;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class JobRegistryTest {

    private static final Instant START = Instant.parse("2026-11-27T08:00:00Z");

    private final TickingClock clock = new TickingClock();
    private final JobRegistry registry = new JobRegistry(clock);

    @Test
    void listsRunningThenWaitingThenFinishedNewestFirst() {
        final JobRegistry.Job later = registry.scheduleAt(JobKind.TRASH_PURGE, "later", START.plusSeconds(3600));
        final JobRegistry.Job sooner = registry.scheduleAt(JobKind.TRASH_PURGE, "sooner", START.plusSeconds(60));
        final JobRegistry.Job queued = registry.queue(JobKind.LIBRARY_SCAN, "queued");
        final JobRegistry.Job failed = registry.queue(JobKind.LIBRARY_SCAN, "failed");
        failed.start();
        failed.fail(new IllegalStateException("disk gone"));
        final JobRegistry.Job succeeded = registry.queue(JobKind.LIBRARY_SCAN, "succeeded");
        succeeded.start();
        succeeded.succeed("3 files");
        final JobRegistry.Job running = registry.queue(JobKind.LIBRARY_DATE_REREAD, "running");
        running.start();
        running.report(5, 20);

        final List<JobDto> list = registry.list();
        assertThat(list).extracting(JobDto::title).containsExactly("running", "queued", "sooner", "later", "succeeded", "failed");
        assertThat(list).extracting(JobDto::state).containsExactly(
                JobState.RUNNING, JobState.SCHEDULED, JobState.SCHEDULED, JobState.SCHEDULED, JobState.SUCCEEDED, JobState.FAILED);
        final JobDto first = list.getFirst();
        assertThat(first.done()).isEqualTo(5);
        assertThat(first.total()).isEqualTo(20);
        assertThat(first.startedAt()).isNotNull();
        assertThat(first.finishedAt()).isNull();
        assertThat(list.get(2).scheduledFor()).isEqualTo(START.plusSeconds(60));
        assertThat(list.get(1).scheduledFor()).isNull();
        assertThat(list.get(4).message()).isEqualTo("3 files");
        assertThat(list.get(5).message()).isEqualTo("IllegalStateException: disk gone");
        assertThat(list.get(5).finishedAt()).isAfter(list.get(5).startedAt());
        assertThat(later).isNotNull();
        assertThat(sooner).isNotNull();
        assertThat(queued).isNotNull();
    }

    @Test
    void keepsAtMostHundredEntriesAndNeverDropsActiveOnes() {
        final JobRegistry.Job waiting = registry.queue(JobKind.LIBRARY_SCAN, "waiting");
        final JobRegistry.Job running = registry.queue(JobKind.LIBRARY_SCAN, "running");
        running.start();
        for (int i = 0; i < 150; i++) {
            final JobRegistry.Job job = registry.queue(JobKind.TRASH_PURGE, "run " + i);
            job.start();
            job.succeed(null);
        }

        final List<JobDto> list = registry.list();
        assertThat(list).hasSize(JobRegistry.MAX_ENTRIES);
        assertThat(list).extracting(JobDto::title).startsWith("running", "waiting", "run 149", "run 148").endsWith("run 52");
        assertThat(waiting).isNotNull();
    }

    @Test
    void finishedJobsStayAsTheyAreAndDiscardedOnesVanish() {
        final JobRegistry.Job job = registry.queue(JobKind.LIBRARY_SCAN, "once");
        job.succeed("done");
        job.fail("too late");
        job.report(1, 2);
        job.discard();
        final JobDto dto = registry.list().getFirst();
        assertThat(dto.state()).isEqualTo(JobState.SUCCEEDED);
        assertThat(dto.message()).isEqualTo("done");
        assertThat(dto.done()).isNull();
        // Finished without ever being started: the start is the end.
        assertThat(dto.startedAt()).isEqualTo(dto.finishedAt());

        final JobRegistry.Job dropped = registry.queue(JobKind.LIBRARY_SCAN, "dropped");
        dropped.discard();
        assertThat(registry.list()).extracting(JobDto::title).containsExactly("once");
    }

    @Test
    void runRecordsTheSummaryOrTheFailure() {
        final int result = registry.run(registry.queue(JobKind.THUMBNAIL_BACKFILL, "ok"), () -> 7, count -> count + " made");
        assertThat(result).isEqualTo(7);
        assertThatThrownBy(() -> registry.run(registry.queue(JobKind.THUMBNAIL_BACKFILL, "broken"), () -> {
            throw new IllegalArgumentException("x".repeat(600));
        }, String::valueOf)).isInstanceOf(IllegalArgumentException.class);

        final List<JobDto> list = registry.list();
        assertThat(list).extracting(JobDto::state).containsExactly(JobState.FAILED, JobState.SUCCEEDED);
        assertThat(list.get(1).message()).isEqualTo("7 made");
        assertThat(list.getFirst().message()).hasSize(501).endsWith("…");
    }

    @Test
    void periodicJobListsItsNextRunAndKeepsOnlyRunsThatDidSomething() {
        final PeriodicJob job = new PeriodicJob(registry, clock, JobKind.TRASH_PURGE, "purge", Duration.ofMinutes(1));
        assertThat(registry.list()).extracting(JobDto::state).containsExactly(JobState.SCHEDULED);

        job.run(Duration.ofHours(1), () -> null);
        assertThat(registry.list()).extracting(JobDto::state).containsExactly(JobState.SCHEDULED);
        assertThat(registry.list().getFirst().scheduledFor()).isAfter(START.plusSeconds(3600));

        job.run(Duration.ofHours(1), () -> "2 assets purged");
        assertThatThrownBy(() -> job.run(Duration.ofHours(1), () -> {
            throw new IllegalStateException("no database");
        })).isInstanceOf(IllegalStateException.class);
        assertThat(registry.list()).extracting(JobDto::state).containsExactly(JobState.SCHEDULED, JobState.FAILED, JobState.SUCCEEDED);
        assertThat(registry.list()).extracting(JobDto::message).containsExactly(null, "IllegalStateException: no database", "2 assets purged");
    }

    /** Moves on a second with every reading, so entries get distinct times in call order. */
    private static final class TickingClock extends Clock {
        private Instant now = START;

        @Override
        public ZoneId getZone() {
            return ZoneOffset.UTC;
        }

        @Override
        public Clock withZone(final ZoneId zone) {
            return this;
        }

        @Override
        public Instant instant() {
            now = now.plusSeconds(1);
            return now;
        }
    }
}
