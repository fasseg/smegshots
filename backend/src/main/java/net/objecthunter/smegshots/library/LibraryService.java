package net.objecthunter.smegshots.library;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import net.objecthunter.smegshots.asset.CaptureDateService;
import net.objecthunter.smegshots.common.Timestamps;
import net.objecthunter.smegshots.error.BadRequestException;
import net.objecthunter.smegshots.error.ConflictException;
import net.objecthunter.smegshots.error.NotFoundException;
import net.objecthunter.smegshots.jobs.JobKind;
import net.objecthunter.smegshots.jobs.JobRegistry;
import net.objecthunter.smegshots.media.StorageLayout;
import net.objecthunter.smegshots.user.UserRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.DisposableBean;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class LibraryService implements DisposableBean {

    private static final Logger log = LoggerFactory.getLogger(LibraryService.class);

    private final ExternalLibraryRepository repository;
    private final UserRepository users;
    private final LibraryScanner scanner;
    private final StorageLayout storage;
    private final ScanIssueRepository issues;
    private final CaptureDateService captureDates;
    private final JobRegistry jobs;
    private final Clock clock;
    private final ExecutorService executor = Executors.newSingleThreadExecutor(runnable -> {
        final Thread thread = new Thread(runnable, "library-scan");
        thread.setDaemon(true);
        return thread;
    });
    private final Set<UUID> scanning = ConcurrentHashMap.newKeySet();
    private final Set<UUID> rereading = ConcurrentHashMap.newKeySet();

    public LibraryService(
            final ExternalLibraryRepository repository,
            final UserRepository users,
            final LibraryScanner scanner,
            final StorageLayout storage,
            final ScanIssueRepository issues,
            final CaptureDateService captureDates,
            final JobRegistry jobs,
            final Clock clock) {
        this.repository = repository;
        this.users = users;
        this.scanner = scanner;
        this.storage = storage;
        this.issues = issues;
        this.captureDates = captureDates;
        this.jobs = jobs;
        this.clock = clock;
    }

    @Transactional(readOnly = true)
    public List<LibraryDto> list() {
        return repository.findAllByOrderByNameAsc().stream().map(this::toDto).toList();
    }

    @Transactional
    public LibraryDto create(final UUID ownerId, final String name, final String rawPath) {
        if (!users.existsById(ownerId)) {
            throw new NotFoundException("Owner not found");
        }
        final Path path = validatePath(rawPath);
        final ExternalLibrary library = ExternalLibrary.builder()
                .id(UUID.randomUUID())
                .ownerId(ownerId)
                .name(name.strip())
                .path(path.toString())
                .createdAt(Timestamps.now(clock))
                .build();
        return toDto(repository.saveAndFlush(library));
    }

    /** Removes the index entries and derivatives; the directory itself is never touched. */
    public void delete(final UUID libraryId) {
        if (!repository.existsById(libraryId)) {
            throw new NotFoundException("Library not found");
        }
        scanner.retireAll(libraryId);
        repository.deleteById(libraryId);
    }

    /** Queues a scan unless one is already running for this library. */
    public boolean requestScan(final UUID libraryId) {
        final ExternalLibrary library = repository.findById(libraryId).orElseThrow(() -> new NotFoundException("Library not found"));
        if (!scanning.add(libraryId)) {
            return false;
        }
        final JobRegistry.Job job = jobs.queue(JobKind.LIBRARY_SCAN, "Scan library " + library.getName());
        executor.submit(() -> {
            job.start();
            try {
                final LibraryScanner.Result result = scanner.scan(libraryId, job);
                if (result.error() != null) {
                    job.fail("Scan stopped: " + result.error());
                } else {
                    job.succeed(result.summary());
                }
            } catch (final RuntimeException e) {
                job.fail(e);
                log.error("Library scan {} failed", libraryId, e);
            } finally {
                scanning.remove(libraryId);
            }
        });
        return true;
    }

    /**
     * Queues a capture-date re-read unless one is already queued. It shares the scan thread, so it never overlaps a
     * scan of the library.
     */
    public boolean requestRereadDates(final UUID libraryId) {
        final ExternalLibrary library = repository.findById(libraryId).orElseThrow(() -> new NotFoundException("Library not found"));
        return submitReread(library) != null;
    }

    /** Re-reads capture dates of every library, one after the other on the scan thread, and waits for all. */
    public void rereadDatesOfAllAndWait() throws InterruptedException {
        for (final ExternalLibrary library : repository.findAll()) {
            final Future<?> done = submitReread(library);
            if (done == null) {
                continue;
            }
            try {
                done.get();
            } catch (final ExecutionException e) {
                log.error("Re-reading capture dates of library {} failed", library.getId(), e.getCause());
            }
        }
    }

    private Future<?> submitReread(final ExternalLibrary library) {
        final UUID libraryId = library.getId();
        if (!rereading.add(libraryId)) {
            return null;
        }
        final JobRegistry.Job job = jobs.queue(JobKind.LIBRARY_DATE_REREAD, "Re-read dates of library " + library.getName());
        return executor.submit(() -> {
            try {
                if (repository.existsById(libraryId)) {
                    jobs.run(job, () -> captureDates.rereadLibrary(libraryId, job), CaptureDateService.Counts::summary);
                } else {
                    // Removed while the job waited.
                    job.discard();
                }
            } catch (final RuntimeException e) {
                job.fail(e);
                log.error("Re-reading capture dates of library {} failed", libraryId, e);
            } finally {
                rereading.remove(libraryId);
            }
        });
    }

    public void requestScanAll() {
        repository.findAll().forEach(library -> requestScan(library.getId()));
    }

    /** Runs a scan on the calling thread; used by tests and startup checks. */
    public LibraryScanner.Result scanNow(final UUID libraryId) {
        if (!scanning.add(libraryId)) {
            throw new ConflictException("Scan already running");
        }
        try {
            return scanner.scan(libraryId);
        } finally {
            scanning.remove(libraryId);
        }
    }

    private Path validatePath(final String rawPath) {
        final Path candidate = Path.of(rawPath.strip());
        if (!candidate.isAbsolute()) {
            throw new BadRequestException("Path must be absolute");
        }
        final Path path = candidate.toAbsolutePath().normalize();
        if (!Files.isDirectory(path)) {
            throw new BadRequestException("Not a directory: " + path);
        }
        if (!Files.isReadable(path)) {
            throw new BadRequestException("Directory is not readable by the service: " + path);
        }
        final Path storageRoot = storage.root();
        if (path.startsWith(storageRoot) || storageRoot.startsWith(path)) {
            throw new BadRequestException("Directory overlaps the storage root");
        }
        for (final ExternalLibrary other : repository.findAll()) {
            final Path otherPath = Path.of(other.getPath());
            if (path.startsWith(otherPath) || otherPath.startsWith(path)) {
                throw new ConflictException("Directory overlaps library '" + other.getName() + "'");
            }
        }
        return path;
    }

    private LibraryDto toDto(final ExternalLibrary library) {
        final String owner = users.findById(library.getOwnerId()).map(user -> user.getUsername()).orElse("?");
        return LibraryDto.from(library, owner, scanning.contains(library.getId()),
                issues.countByLibraryIdAndKind(library.getId(), ScanIssue.Kind.ERROR),
                issues.countByLibraryIdAndKind(library.getId(), ScanIssue.Kind.DUPLICATE));
    }

    /** Problems found by the latest scan, errors first. */
    @Transactional(readOnly = true)
    public List<ScanIssueDto> issues(final UUID libraryId) {
        if (!repository.existsById(libraryId)) {
            throw new NotFoundException("Library not found");
        }
        return issues.findAllByLibraryIdOrderByKindAscPathAsc(libraryId).stream()
                .sorted(java.util.Comparator.comparing(ScanIssue::getKind).thenComparing(ScanIssue::getPath))
                .map(ScanIssueDto::from)
                .toList();
    }

    @Override
    public void destroy() {
        executor.shutdownNow();
    }
}
