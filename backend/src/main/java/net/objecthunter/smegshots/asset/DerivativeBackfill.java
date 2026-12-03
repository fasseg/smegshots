package net.objecthunter.smegshots.asset;

import java.time.Duration;
import java.time.Instant;

import net.objecthunter.smegshots.jobs.JobKind;
import net.objecthunter.smegshots.jobs.JobRegistry;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.scheduling.TaskScheduler;
import org.springframework.stereotype.Component;

/** Once per start: fills in thumbnails that could not be made earlier (new formats, ffmpeg installed later). */
@Component
public class DerivativeBackfill implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(DerivativeBackfill.class);
    private static final Duration DELAY = Duration.ofMinutes(1);

    private final AssetService assetService;
    private final TaskScheduler scheduler;
    private final JobRegistry jobs;

    public DerivativeBackfill(final AssetService assetService, final TaskScheduler scheduler, final JobRegistry jobs) {
        this.assetService = assetService;
        this.scheduler = scheduler;
        this.jobs = jobs;
    }

    @Override
    public void run(final ApplicationArguments args) {
        final Instant at = Instant.now().plus(DELAY);
        final JobRegistry.Job job = jobs.scheduleAt(JobKind.THUMBNAIL_BACKFILL, "Generate missing thumbnails", at);
        scheduler.schedule(() -> {
            final int fixed = jobs.run(job, assetService::regenerateMissingDerivatives,
                    count -> count == 0 ? "No thumbnails were missing" : "Thumbnails generated for " + count + " assets");
            if (fixed > 0) {
                log.info("Generated missing thumbnails for {} assets", fixed);
            }
        }, at);
    }
}
