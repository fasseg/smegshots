package net.objecthunter.smegshots.library;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;

import net.objecthunter.smegshots.config.SmegshotsProperties;
import net.objecthunter.smegshots.jobs.JobKind;
import net.objecthunter.smegshots.jobs.JobRegistry;
import net.objecthunter.smegshots.jobs.PeriodicJob;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.scheduling.TaskScheduler;
import org.springframework.stereotype.Component;

/** Rescans every library at the configured interval, starting shortly after boot. */
@Component
public class LibraryScanScheduler implements ApplicationRunner {

    private static final Duration INITIAL_DELAY = Duration.ofMinutes(2);

    private final LibraryService libraryService;
    private final TaskScheduler scheduler;
    private final JobRegistry jobs;
    private final Clock clock;
    private final Duration interval;

    public LibraryScanScheduler(
            final LibraryService libraryService,
            final TaskScheduler scheduler,
            final JobRegistry jobs,
            final Clock clock,
            final SmegshotsProperties properties) {
        this.libraryService = libraryService;
        this.scheduler = scheduler;
        this.jobs = jobs;
        this.clock = clock;
        this.interval = properties.libraries().scanInterval();
    }

    @Override
    public void run(final ApplicationArguments args) {
        // The scans themselves are listed per library; this entry only says when the next round is due.
        final PeriodicJob round = new PeriodicJob(jobs, clock, JobKind.LIBRARY_SCAN_ALL, "Rescan all libraries", INITIAL_DELAY);
        scheduler.scheduleWithFixedDelay(() -> round.run(interval, () -> {
            libraryService.requestScanAll();
            return null;
        }), Instant.now().plus(INITIAL_DELAY), interval);
    }
}
