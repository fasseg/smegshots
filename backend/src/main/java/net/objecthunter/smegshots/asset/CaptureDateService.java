package net.objecthunter.smegshots.asset;

import java.io.IOException;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

import net.objecthunter.smegshots.common.Timestamps;
import net.objecthunter.smegshots.jobs.JobKind;
import net.objecthunter.smegshots.jobs.JobRegistry;
import net.objecthunter.smegshots.jobs.Progress;
import net.objecthunter.smegshots.library.LibraryPaths;
import net.objecthunter.smegshots.media.StorageLayout;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.DisposableBean;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Re-reads capture dates of indexed assets with the current rules, e.g. after the date logic improved. Only dates move;
 * derivatives stay. A change bumps {@code updatedAt} so change feeds carry it.
 */
@Service
public class CaptureDateService implements DisposableBean {

    private static final Logger log = LoggerFactory.getLogger(CaptureDateService.class);
    private static final int BATCH = 200;
    /** Smaller moves are sub-second precision gains, not worth a resync on every device. */
    private static final Duration SIGNIFICANT = Duration.ofSeconds(1);
    private static final String UPLOADS_TITLE = "Re-read dates of uploads";

    private final AssetRepository repository;
    private final AssetDescriber describer;
    private final StorageLayout storage;
    private final LibraryPaths libraryPaths;
    private final TransactionTemplate transactions;
    private final JobRegistry jobs;
    private final Clock clock;
    private final ExecutorService executor = Executors.newSingleThreadExecutor(runnable -> {
        final Thread thread = new Thread(runnable, "capture-dates");
        thread.setDaemon(true);
        thread.setPriority(Thread.MIN_PRIORITY);
        return thread;
    });
    private final AtomicBoolean uploadsQueued = new AtomicBoolean();

    public CaptureDateService(
            final AssetRepository repository,
            final AssetDescriber describer,
            final StorageLayout storage,
            final LibraryPaths libraryPaths,
            final TransactionTemplate transactions,
            final JobRegistry jobs,
            final Clock clock) {
        this.repository = repository;
        this.describer = describer;
        this.storage = storage;
        this.libraryPaths = libraryPaths;
        this.transactions = transactions;
        this.jobs = jobs;
        this.clock = clock;
    }

    public record Counts(int checked, int updated, int failed) {

        /** One line for the job list. */
        public String summary() {
            return "%d checked, %d updated, %d failed".formatted(checked, updated, failed);
        }
    }

    /** Queues {@link #rereadUploads()} unless it is already queued or running. */
    public boolean requestUploadReread() {
        if (!uploadsQueued.compareAndSet(false, true)) {
            return false;
        }
        final JobRegistry.Job job = jobs.queue(JobKind.UPLOAD_DATE_REREAD, UPLOADS_TITLE);
        executor.submit(() -> {
            try {
                jobs.run(job, () -> rereadUploads(job), Counts::summary);
            } catch (final RuntimeException e) {
                log.error("Re-reading capture dates of uploads failed", e);
            } finally {
                uploadsQueued.set(false);
            }
        });
        return true;
    }

    /** Every active asset of an external library, by the same rules as a scan (server zone, no hint). */
    public Counts rereadLibrary(final UUID libraryId, final Progress progress) {
        final Path root = libraryPaths.root(libraryId);
        final List<UUID> ids = transactions.execute(status -> repository.activeIdsInLibrary(libraryId));
        final Counts counts = reread(ids, progress, asset -> {
            final CaptureTimeResolver.Input facts = describer.captureFacts(
                    LibraryPaths.resolve(root, asset.getOriginalPath()), asset.getOriginalFileName(), asset.getMediaKind());
            return CaptureTimeResolver.resolve(facts.with(null, ZoneId.systemDefault()), Timestamps.now(clock));
        });
        log.info("Library {}: re-read capture dates of {} assets, {} updated, {} failed", libraryId,
                counts.checked(), counts.updated(), counts.failed());
        return counts;
    }

    /**
     * Every active upload of every user. The stored date stands unless the stored original has an embedded date that
     * says otherwise; the stored instant acts as the client hint it usually came from. A weaker embedded date only
     * replaces a stored date that is the file's own time, never one a client sent.
     */
    public Counts rereadUploads() {
        final JobRegistry.Job job = jobs.queue(JobKind.UPLOAD_DATE_REREAD, UPLOADS_TITLE);
        return jobs.run(job, () -> rereadUploads(job), Counts::summary);
    }

    private Counts rereadUploads(final Progress progress) {
        final List<UUID> ids = transactions.execute(status -> repository.activeUploadIds());
        final Counts counts = reread(ids, progress, asset -> {
            final CaptureTimeResolver.Input facts = describer.captureFacts(
                    storage.resolve(asset.getOriginalPath()), asset.getOriginalFileName(), asset.getMediaKind());
            final Instant now = Timestamps.now(clock);
            if (!facts.hasEmbeddedDate()) {
                if (facts.fallback() == null || !datedByFileTime(asset, facts)) {
                    return null;
                }
                // No client date to honour; the offset seen at upload stands in for the uploader's zone.
                return CaptureTimeResolver.resolve(facts.with(null, storedOffset(asset)), now);
            }
            // The offset the client saw at upload reproduces a hint-based date exactly.
            final CaptureTimeResolver.CaptureTime asUploaded =
                    CaptureTimeResolver.resolve(facts.with(asset.getTakenAt(), storedOffset(asset)), now);
            if (asUploaded.takenAt().equals(asset.getTakenAt())) {
                return asUploaded;
            }
            return CaptureTimeResolver.resolve(facts.with(null, ZoneId.systemDefault()), now);
        });
        log.info("Uploads: re-read capture dates of {} assets, {} updated, {} failed",
                counts.checked(), counts.updated(), counts.failed());
        return counts;
    }

    @FunctionalInterface
    private interface Reader {
        /** New capture time, or null to keep the stored one. */
        CaptureTimeResolver.CaptureTime read(Asset asset) throws IOException;
    }

    private Counts reread(final List<UUID> found, final Progress progress, final Reader reader) {
        final List<UUID> ids = found == null ? List.of() : found;
        int checked = 0;
        int failed = 0;
        final AtomicInteger updated = new AtomicInteger();
        progress.report(0, ids.size());
        for (int from = 0; from < ids.size(); from += BATCH) {
            final List<UUID> batch = ids.subList(from, Math.min(from + BATCH, ids.size()));
            final List<Asset> assets = transactions.execute(status -> repository.findAllById(batch));
            final Map<UUID, CaptureTimeResolver.CaptureTime> changes = new HashMap<>();
            int done = from;
            // Files are read outside any transaction; only the writes of a batch share one.
            for (final Asset asset : assets == null ? List.<Asset>of() : assets) {
                if (asset.getStatus() != AssetStatus.ACTIVE || asset.getOriginalPath() == null) {
                    continue;
                }
                checked++;
                try {
                    final CaptureTimeResolver.CaptureTime read = reader.read(asset);
                    if (read != null && differs(asset, read)) {
                        changes.put(asset.getId(), read);
                    }
                } catch (final IOException | RuntimeException e) {
                    failed++;
                    log.debug("Cannot re-read capture date of asset {}: {}", asset.getId(), e.getMessage());
                }
                progress.report(++done, ids.size());
            }
            if (!changes.isEmpty()) {
                final Instant now = Timestamps.now(clock);
                transactions.executeWithoutResult(status -> {
                    for (final Asset managed : repository.findAllById(new ArrayList<>(changes.keySet()))) {
                        final CaptureTimeResolver.CaptureTime time = changes.get(managed.getId());
                        if (managed.getStatus() == AssetStatus.ACTIVE
                                && managed.correctCaptureTime(time.takenAt(), time.takenAtLocal(), now)) {
                            updated.incrementAndGet();
                        }
                    }
                });
            }
            // Skipped rows (trashed meanwhile) count as done with their batch.
            progress.report(from + batch.size(), ids.size());
        }
        return new Counts(checked, updated.get(), failed);
    }

    private static boolean differs(final Asset asset, final CaptureTimeResolver.CaptureTime read) {
        final Duration instant = Duration.between(asset.getTakenAt(), read.takenAt()).abs();
        final Duration local = Duration.between(asset.getTakenAtLocal(), read.takenAtLocal()).abs();
        return instant.compareTo(SIGNIFICANT) >= 0 || local.compareTo(SIGNIFICANT) >= 0;
    }

    /** Whether the stored date is the modification time of the stored original, which the upload kept. */
    private static boolean datedByFileTime(final Asset asset, final CaptureTimeResolver.Input facts) {
        return Duration.between(asset.getTakenAt(), facts.fileModified()).abs().compareTo(SIGNIFICANT) < 0;
    }

    /** Offset between the stored wall clock and instant, i.e. the zone the date was resolved in. */
    static ZoneOffset storedOffset(final Asset asset) {
        final long seconds = Duration.between(LocalDateTime.ofInstant(asset.getTakenAt(), ZoneOffset.UTC), asset.getTakenAtLocal())
                .getSeconds();
        final long minutes = Math.round(seconds / 60.0);
        return Math.abs(minutes) <= 18 * 60 ? ZoneOffset.ofTotalSeconds((int) minutes * 60) : ZoneOffset.UTC;
    }

    @Override
    public void destroy() {
        executor.shutdownNow();
    }
}
