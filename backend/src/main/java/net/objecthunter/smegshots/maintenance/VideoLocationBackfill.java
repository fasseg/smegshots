package net.objecthunter.smegshots.maintenance;

import java.time.Duration;
import java.time.Instant;

import net.objecthunter.smegshots.asset.VideoLocationService;
import net.objecthunter.smegshots.jobs.JobKind;
import net.objecthunter.smegshots.jobs.JobRegistry;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.scheduling.TaskScheduler;
import org.springframework.stereotype.Component;

/**
 * Once after the upgrade that made the server read where a video was taken: reads it for every video indexed before.
 * New videos get it on upload or scan.
 */
@Component
public class VideoLocationBackfill implements ApplicationRunner {

    static final String TASK = "read-video-locations-v1";

    private static final Logger log = LoggerFactory.getLogger(VideoLocationBackfill.class);
    private static final String TITLE = "Read the locations of videos after the upgrade";

    private final MaintenanceTasks tasks;
    private final VideoLocationService locations;
    private final TaskScheduler scheduler;
    private final JobRegistry jobs;
    private final Duration delay;

    public VideoLocationBackfill(
            final MaintenanceTasks tasks,
            final VideoLocationService locations,
            final TaskScheduler scheduler,
            final JobRegistry jobs,
            @Value("${smegshots.maintenance.startup-delay:3m}") final Duration delay) {
        this.tasks = tasks;
        this.locations = locations;
        this.scheduler = scheduler;
        this.jobs = jobs;
        this.delay = delay;
    }

    @Override
    public void run(final ApplicationArguments args) {
        if (tasks.isDone(TASK)) {
            return;
        }
        // The work runs on a low-priority thread, not the scheduler.
        final Instant at = Instant.now().plus(delay);
        final JobRegistry.Job job = jobs.scheduleAt(JobKind.VIDEO_LOCATION_BACKFILL, TITLE, at);
        scheduler.schedule(() -> {
            final Thread worker = new Thread(() -> runIfPending(job), "video-location-backfill");
            worker.setDaemon(true);
            worker.setPriority(Thread.MIN_PRIORITY);
            worker.start();
        }, at);
    }

    /** Runs the task unless it already completed; true when it ran to the end now. */
    public boolean runIfPending() {
        return runIfPending(jobs.queue(JobKind.VIDEO_LOCATION_BACKFILL, TITLE));
    }

    private boolean runIfPending(final JobRegistry.Job job) {
        if (tasks.isDone(TASK)) {
            job.discard();
            return false;
        }
        log.info("Reading the locations of all videos once after the upgrade");
        job.start();
        final VideoLocationService.Counts counts;
        try {
            counts = locations.fillMissing(job);
        } catch (final RuntimeException e) {
            log.error("Video location backfill failed; it runs again on the next start", e);
            job.fail(e);
            return false;
        }
        if (counts.nothingReadable()) {
            // ffprobe missing or the storage away: finishing now would leave every video without a position for good.
            job.fail("None of %d videos could be read (is ffprobe installed?); it runs again on the next start".formatted(counts.checked()));
            return false;
        }
        tasks.markDone(TASK);
        job.succeed(counts.summary());
        return true;
    }
}
