package net.objecthunter.smegshots.library;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Stream;

import net.objecthunter.smegshots.asset.Asset;
import net.objecthunter.smegshots.asset.AssetDescriber;
import net.objecthunter.smegshots.asset.AssetRepository;
import net.objecthunter.smegshots.asset.AssetSource;
import net.objecthunter.smegshots.asset.AssetStatus;
import net.objecthunter.smegshots.common.Checksums;
import net.objecthunter.smegshots.common.Timestamps;
import net.objecthunter.smegshots.edit.EditFiles;
import net.objecthunter.smegshots.jobs.Progress;
import net.objecthunter.smegshots.media.DerivativeService;
import net.objecthunter.smegshots.media.MediaKind;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

/** Walks a library directory and reconciles the index with what is on disk. Never writes into the directory. */
@Component
public class LibraryScanner {

    private static final Logger log = LoggerFactory.getLogger(LibraryScanner.class);

    private final ExternalLibraryRepository libraries;
    private final AssetRepository assets;
    private final AssetDescriber describer;
    private final DerivativeService derivatives;
    private final TransactionTemplate transactions;
    private final ScanIssueRepository issues;
    private final EditFiles editFiles;
    private final Clock clock;

    public LibraryScanner(
            final ExternalLibraryRepository libraries,
            final AssetRepository assets,
            final AssetDescriber describer,
            final DerivativeService derivatives,
            final TransactionTemplate transactions,
            final ScanIssueRepository issues,
            final EditFiles editFiles,
            final Clock clock) {
        this.libraries = libraries;
        this.assets = assets;
        this.describer = describer;
        this.derivatives = derivatives;
        this.transactions = transactions;
        this.issues = issues;
        this.editFiles = editFiles;
        this.clock = clock;
    }

    /** {@code error} is set when the scan stopped early, e.g. because the directory could not be read. */
    public record Result(int files, int indexed, int duplicates, int removed, int failed, String error) {

        /** One line for the job list. */
        public String summary() {
            return "%d files, %d indexed, %d duplicates, %d removed, %d failed".formatted(files, indexed, duplicates, removed, failed);
        }
    }

    public Result scan(final UUID libraryId) {
        return scan(libraryId, Progress.NONE);
    }

    /** {@code progress} gets the files looked at so far, measured against the file count of the previous scan. */
    public Result scan(final UUID libraryId, final Progress progress) {
        final ExternalLibrary library = transactions.execute(status -> libraries.findById(libraryId).map(found -> {
            found.scanStarted(Timestamps.now(clock));
            return found;
        }).orElse(null));
        if (library == null) {
            return new Result(0, 0, 0, 0, 0, null);
        }
        final Path root = Path.of(library.getPath());
        final Integer expected = library.getFileCount() > 0 ? library.getFileCount() : null;
        final Map<String, Asset> known = new HashMap<>();
        for (final Asset asset : assets.findAllByLibraryIdAndStatusNot(libraryId, AssetStatus.DELETED)) {
            known.put(asset.getOriginalPath(), asset);
        }
        final Set<String> seen = new HashSet<>();
        final java.util.List<ScanIssue> found = new java.util.ArrayList<>();
        int indexed = 0;
        int unchanged = 0;
        int previewsFixed = 0;
        int failed = 0;
        final int[] duplicates = {0};
        String error = null;
        try (Stream<Path> walk = Files.walk(root)) {
            final Iterator<Path> files = walk.filter(Files::isRegularFile)
                    .filter(file -> notHidden(root.relativize(file)))
                    .iterator();
            while (files.hasNext()) {
                final Path file = files.next();
                final Optional<String> mime = MediaKind.mimeTypeForFile(file.getFileName().toString());
                if (mime.isEmpty()) {
                    continue;
                }
                final String relative = root.relativize(file).toString();
                seen.add(relative);
                progress.report(seen.size(), expected);
                try {
                    final long size = Files.size(file);
                    final Instant modified = Files.getLastModifiedTime(file).toInstant().truncatedTo(ChronoUnit.MICROS);
                    final Asset existing = known.get(relative);
                    if (existing != null && existing.getSizeBytes() == size && Objects.equals(existing.getFileModifiedAt(), modified)) {
                        unchanged++;
                        if (!existing.hasThumbnail() && retryPreview(library, existing, file, relative, found)) {
                            previewsFixed++;
                        }
                        continue;
                    }
                    if (existing != null) {
                        retire(existing);
                    }
                    switch (index(library, root, file, relative, mime.get(), modified, found, known)) {
                        case INDEXED -> indexed++;
                        case DUPLICATE -> duplicates[0]++;
                        case SKIPPED -> {
                        }
                    }
                    if (existing != null && existing.getStatus() == AssetStatus.TRASHED) {
                        keepTrashed(existing);
                    }
                } catch (final IOException | RuntimeException e) {
                    failed++;
                    log.warn("Library {}: cannot index {}: {}", library.getName(), relative, describe(e));
                    record(found, library, ScanIssue.Kind.ERROR, relative, describe(e));
                }
            }
        } catch (final IOException | RuntimeException e) {
            error = describe(e);
            log.warn("Library {}: scan of {} aborted: {}", library.getName(), root, error);
            record(found, library, ScanIssue.Kind.ERROR, root.toString(), "Scan stopped: " + error);
        }
        int removed = 0;
        if (error == null) {
            for (final Asset asset : known.values()) {
                if (!seen.contains(asset.getOriginalPath())) {
                    retire(asset);
                    removed++;
                }
            }
        }
        final String summary = error != null ? error : failed > 0 ? failed + " files could not be indexed" : null;
        final int fileCount = seen.size();
        transactions.executeWithoutResult(status -> {
            libraries.findById(libraryId).ifPresent(lib -> lib.scanFinished(Timestamps.now(clock), fileCount, summary));
            issues.deleteAllByLibraryId(libraryId);
            issues.saveAll(found);
        });
        log.info("Library {}: {} files, {} indexed, {} unchanged ({} previews created now), {} duplicates of existing assets, {} removed, {} failed",
                library.getName(), fileCount, indexed, unchanged, previewsFixed, duplicates[0], removed, failed);
        return new Result(fileCount, indexed, duplicates[0], removed, failed, error);
    }

    /** Tombstones every asset of the library; the files stay where they are. */
    public void retireAll(final UUID libraryId) {
        for (final Asset asset : assets.findAllByLibraryIdAndStatusNot(libraryId, AssetStatus.DELETED)) {
            retire(asset);
        }
    }

    private enum Outcome {
        INDEXED,
        DUPLICATE,
        SKIPPED
    }

    private Outcome index(
            final ExternalLibrary library,
            final Path root,
            final Path file,
            final String relative,
            final String mime,
            final Instant modified,
            final java.util.List<ScanIssue> found,
            final Map<String, Asset> known) throws IOException {
        final String checksum = Checksums.sha256Hex(file);
        final Optional<Asset> byChecksum = assets.findByOwnerIdAndChecksum(library.getOwnerId(), checksum);
        if (byChecksum.isPresent()) {
            final Asset match = byChecksum.get();
            if (match.getStatus() == AssetStatus.DELETED && match.getSource() == AssetSource.EXTERNAL) {
                revive(match, library, root, relative, modified, found);
                return Outcome.INDEXED;
            }
            if (movedWithinLibrary(match, library, root)) {
                // Same content, same library, old file gone: the file was moved or renamed, so adopt the new path.
                known.remove(match.getOriginalPath());
                revive(match, library, root, relative, modified, found);
                return Outcome.INDEXED;
            }
            log.info("Library {}: skipping {}, content already present as asset {}", library.getName(), relative, match.getId());
            final String where = match.getSource() == AssetSource.EXTERNAL && match.getOriginalPath() != null
                    ? "library file " + match.getOriginalPath()
                    : "upload " + match.getOriginalFileName();
            record(found, library, ScanIssue.Kind.DUPLICATE, relative,
                    "Same content as " + where + " (asset " + match.getId() + ", " + match.getStatus().name().toLowerCase(java.util.Locale.ROOT) + ")");
            return Outcome.DUPLICATE;
        }
        final AssetDescriber.Description description = describer.describe(AssetDescriber.Input.builder()
                .ownerId(library.getOwnerId())
                .file(file)
                .fileName(file.getFileName().toString())
                .mimeType(mime)
                .checksum(checksum)
                .takenAtHint(null)
                .zone(ZoneId.systemDefault())
                .build());
        final Asset asset = description.assetBuilder()
                .source(AssetSource.EXTERNAL)
                .libraryId(library.getId())
                .originalPath(relative)
                .fileModifiedAt(modified)
                .build();
        final String previewProblem = derivatives.tryGenerate(DerivativeService.Request.builder()
                .ownerId(library.getOwnerId())
                .assetId(asset.getId())
                .kind(description.kind())
                .original(file)
                .durationMs(description.durationMs())
                .build());
        asset.markThumbnail(previewProblem == null);
        try {
            transactions.executeWithoutResult(status -> assets.saveAndFlush(asset));
            if (previewProblem != null) {
                record(found, library, ScanIssue.Kind.ERROR, relative, "Indexed, but no preview: " + previewProblem);
            }
            return Outcome.INDEXED;
        } catch (final DataIntegrityViolationException e) {
            derivatives.delete(library.getOwnerId(), asset.getId());
            log.info("Library {}: skipping {}, indexed concurrently", library.getName(), relative);
            return Outcome.SKIPPED;
        }
    }

    private void revive(final Asset asset, final ExternalLibrary library, final Path root, final String relative,
                        final Instant modified, final java.util.List<ScanIssue> found) {
        // A moved file keeps its edit; tombstones had theirs discarded.
        final Path file = editFiles.effectiveSource(asset, LibraryPaths.resolve(root, relative));
        final String previewProblem = derivatives.tryGenerate(DerivativeService.Request.builder()
                .ownerId(asset.getOwnerId())
                .assetId(asset.getId())
                .kind(asset.isEdited() ? MediaKind.PHOTO : asset.getMediaKind())
                .original(file)
                .durationMs(asset.getDurationMs())
                .build());
        transactions.executeWithoutResult(status -> assets.findById(asset.getId()).ifPresent(managed -> {
            managed.reactivate(Timestamps.now(clock), library.getId(), relative, modified);
            managed.markThumbnail(previewProblem == null);
        }));
        if (previewProblem != null) {
            record(found, library, ScanIssue.Kind.ERROR, relative, "Indexed, but no preview: " + previewProblem);
        }
    }

    /** Retries the preview of an unchanged file that has none; true when it worked, otherwise the reason is logged. */
    private boolean retryPreview(final ExternalLibrary library, final Asset asset, final Path file, final String relative,
                                 final java.util.List<ScanIssue> found) {
        final String previewProblem = derivatives.tryGenerate(DerivativeService.Request.builder()
                .ownerId(asset.getOwnerId())
                .assetId(asset.getId())
                .kind(asset.isEdited() ? MediaKind.PHOTO : asset.getMediaKind())
                .original(editFiles.effectiveSource(asset, file))
                .durationMs(asset.getDurationMs())
                .build());
        if (previewProblem != null) {
            record(found, library, ScanIssue.Kind.ERROR, relative, "No preview: " + previewProblem);
            return false;
        }
        final Instant now = Timestamps.now(clock);
        transactions.executeWithoutResult(status -> assets.findById(asset.getId())
                .ifPresent(managed -> managed.derivativesReady(null, null, now)));
        return true;
    }

    /** A trashed file that was only touched came back active under its old id; it belongs in the trash as before. */
    private void keepTrashed(final Asset trashed) {
        transactions.executeWithoutResult(status -> assets.findById(trashed.getId())
                .filter(managed -> managed.getStatus() == AssetStatus.ACTIVE)
                .ifPresent(managed -> managed.trash(Timestamps.now(clock))));
    }

    private void retire(final Asset asset) {
        transactions.executeWithoutResult(status -> assets.findById(asset.getId())
                .filter(managed -> managed.getStatus() != AssetStatus.DELETED)
                .ifPresent(managed -> managed.markDeleted(Timestamps.now(clock))));
        derivatives.delete(asset.getOwnerId(), asset.getId());
        editFiles.discard(asset);
    }

    private static final int MAX_ISSUES = 2000;

    private static boolean movedWithinLibrary(final Asset match, final ExternalLibrary library, final Path root) {
        return match.getSource() == AssetSource.EXTERNAL
                && (match.getStatus() == AssetStatus.ACTIVE || match.getStatus() == AssetStatus.TRASHED)
                && library.getId().equals(match.getLibraryId())
                && match.getOriginalPath() != null
                && !Files.exists(LibraryPaths.resolve(root, match.getOriginalPath()));
    }

    private void record(final java.util.List<ScanIssue> found, final ExternalLibrary library, final ScanIssue.Kind kind,
                        final String path, final String message) {
        if (found.size() < MAX_ISSUES) {
            found.add(ScanIssue.builder()
                    .libraryId(library.getId())
                    .kind(kind)
                    .path(path)
                    .message(message)
                    .occurredAt(Timestamps.now(clock))
                    .build());
        }
    }

    /** Exception text that still says something when the message is null or only a path. */
    static String describe(final Throwable e) {
        final String message = e.getMessage();
        if (e instanceof java.nio.file.AccessDeniedException) {
            return "Permission denied: " + message;
        }
        if (e instanceof java.nio.file.NoSuchFileException) {
            return "File disappeared during the scan: " + message;
        }
        final String type = e.getClass().getSimpleName();
        return message == null || message.isBlank() ? type : type + ": " + message;
    }

    /** Checks only the part below the library root, so a root inside a dot directory still scans. */
    static boolean notHidden(final Path relative) {
        for (final Path part : relative) {
            final String name = part.toString();
            if (name.startsWith(".") || name.equals("@eaDir") || name.equals("#recycle")) {
                return false;
            }
        }
        return true;
    }

}
