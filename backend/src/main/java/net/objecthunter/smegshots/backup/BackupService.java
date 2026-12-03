package net.objecthunter.smegshots.backup;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;

import net.objecthunter.smegshots.backup.BackupSettings.DestinationType;
import net.objecthunter.smegshots.common.Timestamps;
import net.objecthunter.smegshots.config.SmegshotsProperties;
import net.objecthunter.smegshots.error.BadRequestException;
import net.objecthunter.smegshots.error.ConflictException;
import net.objecthunter.smegshots.jobs.JobKind;
import net.objecthunter.smegshots.jobs.JobRegistry;
import net.objecthunter.smegshots.library.ExternalLibrary;
import net.objecthunter.smegshots.library.ExternalLibraryRepository;
import net.objecthunter.smegshots.media.StorageLayout;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.DisposableBean;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.scheduling.TaskScheduler;
import org.springframework.stereotype.Service;
import tools.jackson.databind.json.JsonMapper;

/**
 * The admin's backup with restic: saves the settings, runs backups on schedule or on request, applies the keep rules
 * and checks the repository. One restic job runs at a time. A snapshot holds the storage root (originals, edits and,
 * if chosen, thumbnails and previews), a fresh database dump and the chosen external libraries; restic encrypts
 * everything with the configured password before it leaves the server.
 */
@Service
public class BackupService implements ApplicationRunner, DisposableBean {

    private static final Logger log = LoggerFactory.getLogger(BackupService.class);
    /** For commands that only talk to the repository briefly. */
    private static final Duration QUICK = Duration.ofMinutes(2);
    /** A run the server slept through starts this long after boot. */
    private static final Duration CATCH_UP_DELAY = Duration.ofMinutes(5);
    private static final Duration VERSION_TTL = Duration.ofMinutes(1);
    private static final int MAX_SNAPSHOTS = 200;

    private final BackupStore store;
    private final ToolRunner tools;
    private final DatabaseDump databaseDump;
    private final SshKeys sshKeys;
    private final ExternalLibraryRepository libraries;
    private final JobRegistry jobs;
    private final TaskScheduler scheduler;
    private final JsonMapper json;
    private final Clock clock;
    private final BackupPaths paths;
    private final String resticPath;
    private final ZoneId zone = ZoneId.systemDefault();
    private final ExecutorService executor = Executors.newSingleThreadExecutor(runnable -> {
        final Thread thread = new Thread(runnable, "backup");
        thread.setDaemon(true);
        return thread;
    });
    /** Set from the request for a run until that run ended. */
    private final AtomicBoolean busy = new AtomicBoolean();
    private final AtomicReference<ToolRunner.Handle> handle = new AtomicReference<>();
    private volatile BackupDto.Running running;

    private final Object scheduleLock = new Object();
    private ScheduledFuture<?> timer;
    private JobRegistry.Job waiting;
    private volatile Instant nextRunAt;

    private final Object snapshotLock = new Object();
    private List<SnapshotDto> snapshots;
    private volatile String resticVersion;
    private volatile Instant versionCheckedAt;

    public BackupService(
            final BackupStore store,
            final ToolRunner tools,
            final DatabaseDump databaseDump,
            final SshKeys sshKeys,
            final ExternalLibraryRepository libraries,
            final JobRegistry jobs,
            final TaskScheduler scheduler,
            final JsonMapper json,
            final Clock clock,
            final StorageLayout storage,
            final SmegshotsProperties properties) {
        this.store = store;
        this.tools = tools;
        this.databaseDump = databaseDump;
        this.sshKeys = sshKeys;
        this.libraries = libraries;
        this.jobs = jobs;
        this.scheduler = scheduler;
        this.json = json;
        this.clock = clock;
        this.paths = new BackupPaths(storage.root());
        this.resticPath = properties.backup().resticPath();
    }

    @Override
    public void run(final ApplicationArguments args) {
        reschedule(true);
    }

    public BackupDto get() {
        final Optional<BackupSettings> settings = store.settings();
        final BackupStore.Status last = store.status();
        final BackupDto.Status status = new BackupDto.Status(resticVersion(), running, nextRunAt,
                last.lastBackupStartedAt(), last.lastBackupFinishedAt(), last.lastBackupOk(), last.lastBackupMessage(),
                last.lastSuccessAt(), last.lastCheckFinishedAt(), last.lastCheckOk(), last.lastCheckMessage(), last.repositoryBytes());
        return new BackupDto(
                settings.map(BackupSettings::withoutSecrets).orElse(null),
                settings.isPresent(),
                settings.map(s -> s.destination().secretKey() != null).orElse(false),
                status);
    }

    public BackupDto save(final BackupSettings incoming) {
        final BackupSettings stored = store.settings().orElse(null);
        final BackupSettings settings = BackupSettings.validated(incoming, stored);
        for (final UUID id : settings.contents().libraryIds()) {
            if (!libraries.existsById(id)) {
                throw new BadRequestException("Unknown library: " + id);
            }
        }
        try {
            // Fails early when the SSH options cannot be built for this storage root.
            new ResticCommands(resticPath, settings, paths).probe();
        } catch (final BackupException e) {
            throw new BadRequestException(e.getMessage());
        }
        store.save(settings);
        synchronized (snapshotLock) {
            snapshots = null;
        }
        reschedule(false);
        log.info("Backup settings saved: {}, schedule {}", settings.destination().label(),
                settings.schedule().enabled() ? "at " + settings.schedule().time() : "off");
        return get();
    }

    /** Tries the saved destination and password without changing anything there. */
    public BackupDto.ConnectionTest test() {
        final BackupSettings settings = required();
        try {
            final ResticCommands restic = commands(settings);
            final ToolRunner.Result probe = tools.run(restic.probe(), restic.environment(), null, QUICK, null);
            if (probe.success()) {
                return new BackupDto.ConnectionTest(true, true, "Repository found and the password opens it.");
            }
            if (ResticOutput.wrongPassword(probe)) {
                return new BackupDto.ConnectionTest(false, true, "There is a repository, but the encryption password does not open it.");
            }
            if (ResticOutput.repositoryMissing(probe)) {
                return new BackupDto.ConnectionTest(true, false, "Connected. There is no repository yet; the first backup creates it.");
            }
            return new BackupDto.ConnectionTest(false, false, ResticOutput.failure(json, probe));
        } catch (final BackupException e) {
            return new BackupDto.ConnectionTest(false, false, e.getMessage());
        }
    }

    /** Starts a backup in the background. */
    public void requestBackup() {
        final BackupSettings settings = required();
        claim();
        final JobRegistry.Job job = jobs.queue(JobKind.BACKUP, backupTitle(settings));
        executor.submit(() -> work(() -> backup(job)));
    }

    /** Starts an integrity check of the repository in the background. */
    public void requestCheck() {
        final BackupSettings settings = required();
        claim();
        final JobRegistry.Job job = jobs.queue(JobKind.BACKUP_CHECK, checkTitle(settings));
        executor.submit(() -> work(() -> check(job)));
    }

    /** Stops the running backup or check; restic keeps what it already uploaded, so the next run continues from there. */
    public void cancel() {
        final ToolRunner.Handle current = handle.get();
        if (current != null) {
            current.stop();
        }
    }

    /** The server's snapshots, newest first, at most {@value #MAX_SNAPSHOTS}; read from the repository on first use and on {@code refresh}. */
    public List<SnapshotDto> snapshots(final boolean refresh) {
        final BackupSettings settings = required();
        synchronized (snapshotLock) {
            if (snapshots == null || refresh) {
                try {
                    final ResticCommands restic = commands(settings);
                    snapshots = readSnapshots(restic, restic.environment());
                } catch (final BackupException e) {
                    throw new ConflictException("Cannot list the snapshots: " + e.getMessage());
                }
            }
            return snapshots;
        }
    }

    /** The public half of the key the server logs in with over SFTP. */
    public String sshPublicKey() {
        try {
            return sshKeys.publicKey(paths);
        } catch (final BackupException e) {
            throw new ConflictException(e.getMessage());
        }
    }

    @Override
    public void destroy() {
        synchronized (scheduleLock) {
            if (timer != null) {
                timer.cancel(false);
            }
        }
        cancel();
        executor.shutdownNow();
    }

    private BackupSettings required() {
        return store.settings().orElseThrow(() -> new ConflictException("Save the backup settings first"));
    }

    private void claim() {
        if (!busy.compareAndSet(false, true)) {
            throw new ConflictException("A backup or check is already running");
        }
    }

    /** Runs {@code task} on the backup thread; {@link #busy} is already set. */
    private void work(final Runnable task) {
        handle.set(new ToolRunner.Handle());
        try {
            task.run();
        } catch (final RuntimeException e) {
            log.error("Backup task failed unexpectedly", e);
        } finally {
            running = null;
            handle.set(null);
            busy.set(false);
        }
    }

    // --- schedule ---------------------------------------------------------------------------------------------------

    /**
     * Lists and arms the next scheduled backup. After a start a run the server slept through is made up for soon,
     * but only when backups ran before: switching the schedule on never starts one right away.
     */
    private void reschedule(final boolean afterStart) {
        synchronized (scheduleLock) {
            if (timer != null) {
                timer.cancel(false);
            }
            if (waiting != null) {
                waiting.discard();
            }
            timer = null;
            waiting = null;
            nextRunAt = null;
            final Optional<BackupSettings> settings = store.settings();
            if (settings.isEmpty() || !settings.get().schedule().enabled()) {
                return;
            }
            final BackupSettings.Schedule schedule = settings.get().schedule();
            final ZonedDateTime now = clock.instant().atZone(zone);
            Instant next = schedule.next(now).toInstant();
            if (afterStart) {
                final Instant lastStart = store.status().lastBackupStartedAt();
                if (lastStart != null && lastStart.isBefore(schedule.previous(now).toInstant())) {
                    next = now.toInstant().plus(CATCH_UP_DELAY);
                }
            }
            final JobRegistry.Job job = jobs.scheduleAt(JobKind.BACKUP, backupTitle(settings.get()), next);
            waiting = job;
            nextRunAt = next;
            timer = scheduler.schedule(() -> scheduledRun(job), next);
        }
    }

    private void scheduledRun(final JobRegistry.Job job) {
        synchronized (scheduleLock) {
            if (waiting != job) {
                // The schedule changed while this timer fired.
                return;
            }
            waiting = null;
            timer = null;
        }
        if (busy.compareAndSet(false, true)) {
            executor.submit(() -> work(() -> {
                if (backup(job)) {
                    checkIfDue();
                }
            }));
        } else {
            log.info("Scheduled backup skipped: a backup or check is still running");
            job.discard();
        }
        reschedule(false);
    }

    private void checkIfDue() {
        final Optional<BackupSettings> settings = store.settings();
        if (settings.isEmpty() || !settings.get().check().enabled()
                || clock.instant().atZone(zone).getDayOfWeek() != settings.get().check().day()) {
            return;
        }
        check(jobs.queue(JobKind.BACKUP_CHECK, checkTitle(settings.get())));
    }

    // --- backup -----------------------------------------------------------------------------------------------------

    /** True when a snapshot was made and the keep rules were applied. */
    private boolean backup(final JobRegistry.Job job) {
        job.start();
        final Instant started = Timestamps.now(clock);
        phase(BackupDto.Running.Kind.BACKUP, "Connecting", started);
        try {
            store.backupStarted(started);
            final String summary = snapshot(job, started);
            store.backupFinished(true, summary);
            job.succeed(summary);
            log.info("Backup finished: {}", summary);
            return true;
        } catch (final BackupException e) {
            store.backupFinished(false, e.getMessage());
            job.fail(e.getMessage());
            log.warn("Backup failed: {}", e.getMessage());
            return false;
        } catch (final RuntimeException e) {
            store.backupFinished(false, "Unexpected error: " + e);
            job.fail(e);
            log.error("Backup failed", e);
            return false;
        }
    }

    private String snapshot(final JobRegistry.Job job, final Instant started) {
        final BackupSettings settings = required();
        final ResticCommands restic = commands(settings);
        final Map<String, String> env = restic.environment();
        final ToolRunner.Handle stop = handle.get();
        ensureRepository(restic, env, stop);
        // A run that was killed leaves its lock behind; locks of live processes stay.
        tools.run(restic.unlock(), env, null, QUICK, stop);

        try {
            if (settings.contents().database()) {
                phase(BackupDto.Running.Kind.BACKUP, "Dumping the database", started);
                databaseDump.writeTo(paths.databaseDump(), stop);
            } else {
                // An old dump would pass for the state of this snapshot.
                Files.deleteIfExists(paths.databaseDump());
            }
        } catch (final IOException e) {
            throw new BackupException("Cannot remove the old database dump: " + e.getMessage(), e);
        }

        phase(BackupDto.Running.Kind.BACKUP, "Uploading", started);
        final AtomicReference<ResticOutput.Summary> summary = new AtomicReference<>();
        final AtomicReference<ResticOutput.Progress> last = new AtomicReference<>();
        final ToolRunner.Result result = tools.run(restic.backup(sources(settings), excludes(settings)), env, line ->
                ResticOutput.json(json, line).ifPresent(node -> {
                    ResticOutput.summary(node).ifPresent(summary::set);
                    ResticOutput.progress(node).ifPresent(progress -> {
                        last.set(progress);
                        job.report(clamp(progress.filesDone()), clamp(progress.totalFiles()));
                        running = new BackupDto.Running(BackupDto.Running.Kind.BACKUP, "Uploading", started, progress.percent(),
                                progress.filesDone(), progress.totalFiles(), progress.bytesDone(), progress.totalBytes(),
                                progress.secondsRemaining());
                    });
                }), null, stop);
        if (stop.stopped() || result.exitCode() == 130) {
            throw new BackupException("Cancelled. What was uploaded stays in the repository; the next backup continues from there.");
        }
        // 3: a snapshot was made, but some files could not be read.
        final boolean incomplete = result.exitCode() == 3;
        if ((!result.success() && !incomplete) || summary.get() == null || summary.get().snapshotId() == null) {
            throw new BackupException("restic backup failed: " + ResticOutput.failure(json, result));
        }
        final ResticOutput.Summary made = summary.get();
        job.report(clamp(made.totalFiles()), clamp(made.totalFiles()));
        final StringBuilder text = new StringBuilder("Snapshot %s: %d files, %s; %d new, %d changed, %s added".formatted(
                shortId(made.snapshotId()), made.totalFiles(), ResticOutput.bytes(made.totalBytes()), made.filesNew(),
                made.filesChanged(), ResticOutput.bytes(made.bytesAdded())));
        if (incomplete) {
            final String first = ResticOutput.firstItemError(json, result);
            final long errors = last.get() == null ? 0 : last.get().errors();
            text.append(". Not everything could be read")
                    .append(errors > 0 ? " (" + errors + " problems)" : "")
                    .append(first == null ? "" : ", e.g. " + first);
        }

        if (settings.retention().any()) {
            phase(BackupDto.Running.Kind.BACKUP, settings.retention().prune() ? "Removing old snapshots and their data" : "Removing old snapshots", started);
            final ToolRunner.Result forget = tools.run(restic.forget(), env, null, null, stop);
            if (!forget.success()) {
                throw new BackupException(text + ". The snapshot is saved, but removing old snapshots failed: " + ResticOutput.failure(json, forget));
            }
            final int removed = ResticOutput.forgotten(json, forget.output());
            if (removed > 0) {
                text.append(". ").append(removed).append(removed == 1 ? " old snapshot removed" : " old snapshots removed");
            }
        }

        phase(BackupDto.Running.Kind.BACKUP, "Reading the repository size", started);
        refreshRepositoryFacts(restic, env, stop);
        return text.toString();
    }

    private void ensureRepository(final ResticCommands restic, final Map<String, String> env, final ToolRunner.Handle stop) {
        final ToolRunner.Result probe = tools.run(restic.probe(), env, null, QUICK, stop);
        if (probe.success()) {
            return;
        }
        if (ResticOutput.wrongPassword(probe)) {
            throw new BackupException("The encryption password does not open the repository");
        }
        if (!ResticOutput.repositoryMissing(probe)) {
            throw new BackupException("Cannot reach the repository: " + ResticOutput.failure(json, probe));
        }
        final ToolRunner.Result init = tools.run(restic.init(), env, null, QUICK, stop);
        if (!init.success()) {
            throw new BackupException("Cannot create the repository: " + ResticOutput.failure(json, init));
        }
        log.info("Created the restic repository");
    }

    /** Size and snapshot list for the admin page; a failure here does not spoil the backup. */
    private void refreshRepositoryFacts(final ResticCommands restic, final Map<String, String> env, final ToolRunner.Handle stop) {
        try {
            final ToolRunner.Result stats = tools.run(restic.stats(), env, null, Duration.ofMinutes(30), stop);
            if (stats.success()) {
                ResticOutput.totalSize(json, stats.output()).ifPresent(store::repositoryBytes);
            }
            final List<SnapshotDto> fresh = readSnapshots(restic, env);
            synchronized (snapshotLock) {
                snapshots = fresh;
            }
        } catch (final RuntimeException e) {
            log.debug("Could not read repository size and snapshots: {}", e.getMessage());
        }
    }

    private List<SnapshotDto> readSnapshots(final ResticCommands restic, final Map<String, String> env) {
        final ToolRunner.Result result = tools.run(restic.snapshots(), env, null, QUICK, null);
        if (ResticOutput.repositoryMissing(result)) {
            return List.of();
        }
        if (!result.success()) {
            throw new BackupException(ResticOutput.failure(json, result));
        }
        final List<SnapshotDto> all = ResticOutput.snapshots(json, result.output());
        return List.copyOf(all.subList(0, Math.min(MAX_SNAPSHOTS, all.size())));
    }

    private List<Path> sources(final BackupSettings settings) {
        final List<Path> sources = new ArrayList<>();
        sources.add(paths.storageRoot());
        for (final ExternalLibrary library : libraries.findAllById(settings.contents().libraryIds())) {
            sources.add(Path.of(library.getPath()));
        }
        return sources;
    }

    private List<String> excludes(final BackupSettings settings) {
        final List<String> excludes = new ArrayList<>();
        // Half-uploaded files, restic's own cache and the key that opens the destination have no place in a snapshot.
        excludes.add(paths.storageRoot().resolve("tmp").toString());
        excludes.add(paths.cache().toString());
        excludes.add(paths.sshDir().toString());
        if (!settings.contents().derivatives()) {
            excludes.add(paths.storageRoot().resolve("derivatives").toString());
        }
        excludes.addAll(settings.contents().excludes());
        return excludes;
    }

    // --- check ------------------------------------------------------------------------------------------------------

    private void check(final JobRegistry.Job job) {
        job.start();
        final Instant started = Timestamps.now(clock);
        phase(BackupDto.Running.Kind.CHECK, "Checking the repository", started);
        try {
            final BackupSettings settings = required();
            final ResticCommands restic = commands(settings);
            final ToolRunner.Handle stop = handle.get();
            final ToolRunner.Result result = tools.run(restic.check(), restic.environment(), null, null, stop);
            if (stop.stopped() || result.exitCode() == 130) {
                throw new BackupException("Cancelled");
            }
            if (!result.success()) {
                throw new BackupException("The check found problems: " + ResticOutput.failure(json, result));
            }
            final int percent = settings.check().readDataPercent();
            final String summary = percent > 0
                    ? "No errors found; structure checked and " + percent + " % of the data read back"
                    : "No errors found; structure checked";
            store.checkFinished(true, summary);
            job.succeed(summary);
            log.info("Repository check finished: {}", summary);
        } catch (final BackupException e) {
            store.checkFinished(false, e.getMessage());
            job.fail(e.getMessage());
            log.warn("Repository check failed: {}", e.getMessage());
        } catch (final RuntimeException e) {
            store.checkFinished(false, "Unexpected error: " + e);
            job.fail(e);
            log.error("Repository check failed", e);
        }
    }

    // --- helpers ----------------------------------------------------------------------------------------------------

    /** Commands for {@code settings}, with the local files they rely on in place. */
    private ResticCommands commands(final BackupSettings settings) {
        try {
            Files.createDirectories(paths.cache());
        } catch (final IOException e) {
            throw new BackupException("Cannot create " + paths.cache() + ": " + e.getMessage(), e);
        }
        if (settings.destination().type() == DestinationType.SFTP) {
            sshKeys.publicKey(paths);
        }
        return new ResticCommands(resticPath, settings, paths);
    }

    private void phase(final BackupDto.Running.Kind kind, final String phase, final Instant started) {
        running = new BackupDto.Running(kind, phase, started, null, null, null, null, null, null);
    }

    /** restic's version, or null when it cannot be run; asked again after a minute so an install shows up. */
    private String resticVersion() {
        final Instant now = clock.instant();
        final Instant checked = versionCheckedAt;
        if (checked == null || Duration.between(checked, now).compareTo(VERSION_TTL) > 0) {
            String version = null;
            try {
                final ToolRunner.Result result = tools.run(List.of(resticPath, "version"), Map.of(), null, Duration.ofSeconds(10), null);
                version = result.success() ? ResticOutput.version(result.output()).orElse("unknown") : null;
            } catch (final BackupException e) {
                log.debug("restic is not available: {}", e.getMessage());
            }
            resticVersion = version;
            versionCheckedAt = now;
        }
        return resticVersion;
    }

    private static String backupTitle(final BackupSettings settings) {
        return "Back up to " + settings.destination().label();
    }

    private static String checkTitle(final BackupSettings settings) {
        return "Check backup at " + settings.destination().label();
    }

    private static String shortId(final String id) {
        return id.length() > 8 ? id.substring(0, 8) : id;
    }

    private static int clamp(final long value) {
        return (int) Math.min(Integer.MAX_VALUE, Math.max(0, value));
    }
}
