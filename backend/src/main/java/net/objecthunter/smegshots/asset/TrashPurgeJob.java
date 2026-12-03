package net.objecthunter.smegshots.asset;

import java.time.Clock;
import java.time.Duration;

import net.objecthunter.smegshots.jobs.JobKind;
import net.objecthunter.smegshots.jobs.JobRegistry;
import net.objecthunter.smegshots.jobs.PeriodicJob;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

@Component
public class TrashPurgeJob {

    private static final Logger log = LoggerFactory.getLogger(TrashPurgeJob.class);
    private static final String INITIAL_DELAY = "PT1M";
    private static final String INTERVAL = "PT1H";

    private final AssetService assetService;
    private final PeriodicJob job;

    public TrashPurgeJob(final AssetService assetService, final JobRegistry jobs, final Clock clock) {
        this.assetService = assetService;
        this.job = new PeriodicJob(jobs, clock, JobKind.TRASH_PURGE, "Purge expired trash", Duration.parse(INITIAL_DELAY));
    }

    @Scheduled(initialDelayString = INITIAL_DELAY, fixedDelayString = INTERVAL)
    public void purgeExpiredTrash() {
        job.run(Duration.parse(INTERVAL), () -> {
            final int purged = assetService.purgeExpired();
            if (purged == 0) {
                return null;
            }
            log.info("Purged {} assets whose trash retention expired", purged);
            return purged + " assets purged";
        });
    }
}
