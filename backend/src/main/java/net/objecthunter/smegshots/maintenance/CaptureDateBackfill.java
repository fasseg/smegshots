package net.objecthunter.smegshots.maintenance;

import java.time.Duration;
import java.time.Instant;

import net.objecthunter.smegshots.asset.CaptureDateService;
import net.objecthunter.smegshots.jobs.JobKind;
import net.objecthunter.smegshots.jobs.JobRegistry;
import net.objecthunter.smegshots.library.LibraryService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.scheduling.TaskScheduler;
import org.springframework.stereotype.Component;

/**
 * Once after an upgrade that improved capture-date reading: re-reads the dates of every library and upload. The task
 * name's version goes up with each such improvement, so it runs once more.
 */
@Component
public class CaptureDateBackfill implements ApplicationRunner {

    static final String TASK = "reread-capture-dates-v2";

    private static final Logger log = LoggerFactory.getLogger(CaptureDateBackfill.class);
    private static final String TITLE = "Re-read all capture dates after the upgrade";

    private final MaintenanceTasks tasks;
    private final LibraryService libraries;
    private final CaptureDateService captureDates;
    private final TaskScheduler scheduler;
    private final JobRegistry jobs;
    private final Duration delay;

    public CaptureDateBackfill(
            final MaintenanceTasks tasks,
            final LibraryService libraries,
            final CaptureDateService captureDates,
            final TaskScheduler scheduler,
            final JobRegistry jobs,
            @Value("${smegshots.maintenance.startup-delay:3m}") final Duration delay) {
        this.tasks = tasks;
        this.libraries = libraries;
        this.captureDates = captureDates;
        this.scheduler = scheduler;
        this.jobs = jobs;
        this.delay = delay;
    }

    @Override
    public void run(final ApplicationArguments args) {
        if (tasks.isDone(TASK)) {
            return;
        }
        // After the first scheduled scans are queued; the work itself runs on a low-priority thread, not the scheduler.
        final Instant at = Instant.now().plus(delay);
        final JobRegistry.Job job = jobs.scheduleAt(JobKind.CAPTURE_DATE_BACKFILL, TITLE, at);
        scheduler.schedule(() -> {
            final Thread worker = new Thread(() -> runIfPending(job), "capture-date-backfill");
            worker.setDaemon(true);
            worker.setPriority(Thread.MIN_PRIORITY);
            worker.start();
        }, at);
    }

    /** Runs the task unless it already completed; true when it ran to the end now. */
    public boolean runIfPending() {
        return runIfPending(jobs.queue(JobKind.CAPTURE_DATE_BACKFILL, TITLE));
    }

    /** The re-reads it starts are listed as jobs of their own; {@code job} spans all of them. */
    private boolean runIfPending(final JobRegistry.Job job) {
        if (tasks.isDone(TASK)) {
            job.discard();
            return false;
        }
        log.info("Re-reading capture dates of all libraries and uploads once after the upgrade");
        job.start();
        try {
            libraries.rereadDatesOfAllAndWait();
            captureDates.rereadUploads();
        } catch (final InterruptedException e) {
            Thread.currentThread().interrupt();
            job.fail("Interrupted; it runs again on the next start");
            return false;
        } catch (final RuntimeException e) {
            log.error("Capture date backfill failed; it runs again on the next start", e);
            job.fail(e);
            return false;
        }
        tasks.markDone(TASK);
        job.succeed("All libraries and uploads re-read");
        return true;
    }
}
