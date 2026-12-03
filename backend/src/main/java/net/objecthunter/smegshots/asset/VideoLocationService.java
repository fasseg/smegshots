package net.objecthunter.smegshots.asset;

import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;

import net.objecthunter.smegshots.common.Timestamps;
import net.objecthunter.smegshots.jobs.Progress;
import net.objecthunter.smegshots.library.LibraryPaths;
import net.objecthunter.smegshots.media.StorageLayout;
import net.objecthunter.smegshots.media.VideoInfo;
import net.objecthunter.smegshots.media.VideoProbe;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Reads the position of videos indexed before the server read it. A position that is found bumps {@code updatedAt} so
 * change feeds carry it.
 */
@Service
public class VideoLocationService {

    private static final Logger log = LoggerFactory.getLogger(VideoLocationService.class);
    private static final int BATCH = 200;

    private final AssetRepository repository;
    private final VideoProbe videoProbe;
    private final StorageLayout storage;
    private final LibraryPaths libraryPaths;
    private final TransactionTemplate transactions;
    private final Clock clock;

    public VideoLocationService(
            final AssetRepository repository,
            final VideoProbe videoProbe,
            final StorageLayout storage,
            final LibraryPaths libraryPaths,
            final TransactionTemplate transactions,
            final Clock clock) {
        this.repository = repository;
        this.videoProbe = videoProbe;
        this.storage = storage;
        this.libraryPaths = libraryPaths;
        this.transactions = transactions;
        this.clock = clock;
    }

    /** {@code failed} counts videos whose file could not be read at all. */
    public record Counts(int checked, int updated, int failed) {

        /** One line for the job list. */
        public String summary() {
            return "%d videos checked, %d with a location, %d unreadable".formatted(checked, updated, failed);
        }

        /** Not one file could be read: ffprobe is missing or the storage is away, so the run says nothing. */
        public boolean nothingReadable() {
            return checked > 0 && failed == checked;
        }
    }

    /** Every video without a position, uploads and library files alike. */
    public Counts fillMissing(final Progress progress) {
        final List<UUID> found = transactions.execute(status -> repository.videoIdsWithoutLocation());
        final List<UUID> ids = found == null ? List.of() : found;
        int checked = 0;
        int failed = 0;
        final AtomicInteger updated = new AtomicInteger();
        progress.report(0, ids.size());
        for (int from = 0; from < ids.size(); from += BATCH) {
            final List<UUID> batch = ids.subList(from, Math.min(from + BATCH, ids.size()));
            final List<Asset> assets = transactions.execute(status -> repository.findAllById(batch));
            final Map<UUID, VideoInfo> located = new HashMap<>();
            int done = from;
            // Files are read outside any transaction; only the writes of a batch share one.
            for (final Asset asset : assets == null ? List.<Asset>of() : assets) {
                if (asset.getStatus() == AssetStatus.DELETED || asset.getOriginalPath() == null || asset.getLatitude() != null) {
                    continue;
                }
                checked++;
                final Optional<VideoInfo> info = probe(asset);
                if (info.isEmpty()) {
                    failed++;
                } else if (info.get().latitude() != null && info.get().longitude() != null) {
                    located.put(asset.getId(), info.get());
                }
                progress.report(++done, ids.size());
            }
            if (!located.isEmpty()) {
                final Instant now = Timestamps.now(clock);
                transactions.executeWithoutResult(status -> {
                    for (final Asset managed : repository.findAllById(new ArrayList<>(located.keySet()))) {
                        final VideoInfo info = located.get(managed.getId());
                        if (managed.getStatus() != AssetStatus.DELETED
                                && managed.fillLocation(info.latitude(), info.longitude(), now)) {
                            updated.incrementAndGet();
                        }
                    }
                });
            }
            progress.report(from + batch.size(), ids.size());
        }
        final Counts counts = new Counts(checked, updated.get(), failed);
        log.info("Video locations: {}", counts.summary());
        return counts;
    }

    private Optional<VideoInfo> probe(final Asset asset) {
        try {
            final Path file = asset.getSource() == AssetSource.EXTERNAL
                    ? libraryPaths.resolve(asset.getLibraryId(), asset.getOriginalPath())
                    : storage.resolve(asset.getOriginalPath());
            return videoProbe.probe(file);
        } catch (final RuntimeException e) {
            log.debug("Cannot read the location of video {}: {}", asset.getId(), e.getMessage());
            return Optional.empty();
        }
    }
}
