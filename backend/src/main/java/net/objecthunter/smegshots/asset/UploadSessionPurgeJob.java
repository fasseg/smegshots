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
public class UploadSessionPurgeJob {

    private static final Logger log = LoggerFactory.getLogger(UploadSessionPurgeJob.class);
    private static final String INITIAL_DELAY = "PT2M";
    private static final String INTERVAL = "PT1H";

    private final UploadSessionService uploadSessionService;
    private final PeriodicJob job;

    public UploadSessionPurgeJob(final UploadSessionService uploadSessionService, final JobRegistry jobs, final Clock clock) {
        this.uploadSessionService = uploadSessionService;
        this.job = new PeriodicJob(jobs, clock, JobKind.UPLOAD_SESSION_PURGE, "Purge expired upload sessions", Duration.parse(INITIAL_DELAY));
    }

    @Scheduled(initialDelayString = INITIAL_DELAY, fixedDelayString = INTERVAL)
    public void purgeExpiredSessions() {
        job.run(Duration.parse(INTERVAL), () -> {
            final int purged = uploadSessionService.purgeExpired();
            if (purged == 0) {
                return null;
            }
            log.info("Purged {} expired or orphaned upload sessions", purged);
            return purged + " sessions purged";
        });
    }
}
