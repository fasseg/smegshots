package net.objecthunter.smegshots.asset;

import java.io.IOException;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

import net.objecthunter.smegshots.common.Checksums;
import net.objecthunter.smegshots.common.Timestamps;
import net.objecthunter.smegshots.config.SmegshotsProperties;
import net.objecthunter.smegshots.error.BadRequestException;
import net.objecthunter.smegshots.error.ContentTooLargeException;
import net.objecthunter.smegshots.error.InsufficientStorageException;
import net.objecthunter.smegshots.error.NotFoundException;
import net.objecthunter.smegshots.media.StorageLayout;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

/** Resumable uploads: bytes are appended to a part file in chunks, then verified and ingested like a normal upload. */
@Service
public class UploadSessionService {

    public static final long MAX_CHUNK_BYTES = 256L * 1024 * 1024;
    static final long DISK_HEADROOM_BYTES = 1024L * 1024 * 1024;

    private static final Logger log = LoggerFactory.getLogger(UploadSessionService.class);
    private static final int BUFFER = 1 << 16;
    private static final String PART_SUFFIX = ".part";
    private static final Duration ORPHAN_MIN_AGE = Duration.ofHours(1);

    private final UploadSessionRepository sessions;
    private final AssetRepository assets;
    private final AssetService assetService;
    private final StorageLayout storage;
    private final TransactionTemplate transactions;
    private final Duration ttl;
    private final Clock clock;
    /** Sessions with a chunk or completion in progress; a second request for the same session gets 409. */
    private final Set<UUID> busy = ConcurrentHashMap.newKeySet();

    public UploadSessionService(
            final UploadSessionRepository sessions,
            final AssetRepository assets,
            final AssetService assetService,
            final StorageLayout storage,
            final TransactionTemplate transactions,
            final SmegshotsProperties properties,
            final Clock clock) {
        this.sessions = sessions;
        this.assets = assets;
        this.assetService = assetService;
        this.storage = storage;
        this.transactions = transactions;
        this.ttl = properties.uploads().sessionTtl();
        this.clock = clock;
    }

    /** Result of opening a session: either a session to upload into or the asset that already holds this content. */
    public sealed interface Start permits Opened, AlreadyStored {
    }

    public record Opened(UploadSessionDto session, boolean created) implements Start {
    }

    public record AlreadyStored(UploadResult result) implements Start {
    }

    // ---------------------------------------------------------------- open

    public Start open(final UUID ownerId, final UploadSessionRequest request) throws IOException {
        final UploadMetadata metadata = request.metadata().withEffectiveMimeType().withLowerCaseChecksum();
        AssetService.requireMediaKind(metadata);
        metadata.zone(); // 400 on unknown zones before any bytes are sent
        final long size = request.size();
        final Optional<Asset> asset = assets.findByOwnerIdAndChecksum(ownerId, metadata.checksum());
        final Optional<UploadSession> existing = sessions.findByOwnerIdAndChecksum(ownerId, metadata.checksum());
        if (asset.isPresent()) {
            existing.ifPresent(this::discard);
            return new AlreadyStored(UploadResult.existing(asset.get()));
        }
        final Instant now = Timestamps.now(clock);
        if (existing.isPresent()) {
            final UploadSession session = existing.get();
            if (session.getSize() == size && !session.isExpired(now, ttl)) {
                final Optional<UploadSession> refreshed = transactions.execute(status -> sessions.findById(session.getId())
                        .map(managed -> {
                            managed.refresh(metadata, now);
                            return managed;
                        }));
                if (refreshed != null && refreshed.isPresent()) {
                    return new Opened(dto(refreshed.get()), false);
                }
            } else {
                discard(session);
            }
        }
        requireDiskSpace(size);
        final UploadSession session = UploadSession.builder()
                .id(UUID.randomUUID())
                .ownerId(ownerId)
                .metadata(metadata)
                .size(size)
                .createdAt(now)
                .build();
        try {
            transactions.executeWithoutResult(status -> sessions.saveAndFlush(session));
        } catch (final DataIntegrityViolationException e) {
            // A concurrent create for the same content won.
            final UploadSession winner = sessions.findByOwnerIdAndChecksum(ownerId, metadata.checksum()).orElseThrow(() -> e);
            return new Opened(dto(winner), false);
        }
        Files.deleteIfExists(storage.uploadPartPath(session.getId()));
        Files.createFile(storage.uploadPartPath(session.getId()));
        return new Opened(dto(session), true);
    }

    private void requireDiskSpace(final long size) throws IOException {
        final long usable = Files.getFileStore(storage.uploadsDir()).getUsableSpace();
        if (usable - DISK_HEADROOM_BYTES < size) {
            throw new InsufficientStorageException("Not enough free space on the server for " + size + " bytes");
        }
    }

    // ---------------------------------------------------------------- status

    public UploadSessionDto get(final UUID ownerId, final UUID id) throws IOException {
        return dto(findActive(ownerId, id));
    }

    // ---------------------------------------------------------------- append

    /** Appends a chunk at {@code offset}. Bytes received before a disconnect stay; the offset is the part file's length. */
    public UploadSessionDto append(final UUID ownerId, final UUID id, final long offset, final long contentLength, final InputStream body)
            throws IOException {
        findActive(ownerId, id);
        if (contentLength > MAX_CHUNK_BYTES) {
            throw new ContentTooLargeException("Chunks may be at most " + MAX_CHUNK_BYTES + " bytes");
        }
        acquire(ownerId, id);
        try {
            final UploadSession session = findActive(ownerId, id);
            final Path part = storage.uploadPartPath(id);
            final long current = partLength(part);
            if (offset != current) {
                throw new UploadSessionConflictException(dto(session, current), "Offset mismatch: server has " + current + " bytes");
            }
            final long remaining = session.getSize() - current;
            if (contentLength > remaining) {
                throw new BadRequestException("Chunk exceeds the declared size");
            }
            try {
                write(body, part, current, Math.min(remaining, MAX_CHUNK_BYTES), remaining <= MAX_CHUNK_BYTES);
            } finally {
                touchAfterWrite(id, part);
            }
            return dto(session, partLength(part));
        } finally {
            busy.remove(id);
        }
    }

    private static void write(final InputStream body, final Path part, final long start, final long limit, final boolean sizeBound)
            throws IOException {
        try (FileChannel channel = FileChannel.open(part, StandardOpenOption.CREATE, StandardOpenOption.WRITE)) {
            channel.position(start);
            final byte[] buffer = new byte[BUFFER];
            long written = 0;
            while (true) {
                final int read = read(body, buffer);
                if (read < 0) {
                    break;
                }
                if (written + read > limit) {
                    channel.truncate(start);
                    if (sizeBound) {
                        throw new BadRequestException("Chunk exceeds the declared size");
                    }
                    throw new ContentTooLargeException("Chunks may be at most " + MAX_CHUNK_BYTES + " bytes");
                }
                final ByteBuffer chunk = ByteBuffer.wrap(buffer, 0, read);
                while (chunk.hasRemaining()) {
                    channel.write(chunk);
                }
                written += read;
            }
            channel.force(false);
        }
    }

    /** Read failures mean the client went away; what was written so far is kept. */
    private static int read(final InputStream body, final byte[] buffer) {
        try {
            return body.read(buffer);
        } catch (final IOException e) {
            throw new BadRequestException("Upload interrupted: " + e.getMessage());
        }
    }

    private void touchAfterWrite(final UUID id, final Path part) throws IOException {
        final Instant now = Timestamps.now(clock);
        final Boolean present = transactions.execute(status -> sessions.findById(id)
                .map(session -> {
                    session.touch(now);
                    return true;
                })
                .orElse(false));
        if (!Boolean.TRUE.equals(present)) {
            // Deleted while the chunk was streaming.
            Files.deleteIfExists(part);
            throw new NotFoundException("Upload session not found");
        }
    }

    // ---------------------------------------------------------------- complete

    /** Verifies the checksum and ingests the part file like {@code POST /assets}; the session is gone afterwards. */
    public UploadResult complete(final UUID ownerId, final UUID id) throws IOException {
        findActive(ownerId, id);
        acquire(ownerId, id);
        try {
            final UploadSession session = findActive(ownerId, id);
            final Path part = storage.uploadPartPath(id);
            final long current = partLength(part);
            if (current != session.getSize()) {
                throw new UploadSessionConflictException(dto(session, current),
                        "Upload incomplete: " + current + " of " + session.getSize() + " bytes");
            }
            if (!Files.exists(part)) {
                Files.createFile(part);
            }
            final String checksum = Checksums.sha256Hex(part);
            if (!checksum.equals(session.getChecksum())) {
                discard(session);
                throw new BadRequestException("Checksum mismatch: content hashes to " + checksum);
            }
            final UploadResult result = assetService.ingest(ownerId, session.metadata(), part, checksum);
            discard(session);
            return result;
        } finally {
            busy.remove(id);
        }
    }

    // ---------------------------------------------------------------- delete

    public void delete(final UUID ownerId, final UUID id) {
        discard(sessions.findByIdAndOwnerId(id, ownerId).orElseThrow(() -> new NotFoundException("Upload session not found")));
    }

    // ---------------------------------------------------------------- purge

    /** Deletes sessions idle longer than the TTL and part files without a session. */
    public int purgeExpired() {
        final Instant now = Timestamps.now(clock);
        final List<UploadSession> expired = sessions.findAllByUpdatedAtLessThanEqual(now.minus(ttl));
        int purged = 0;
        for (final UploadSession session : expired) {
            if (!busy.contains(session.getId())) {
                discard(session);
                purged++;
            }
        }
        return purged + purgeOrphans(now);
    }

    private int purgeOrphans(final Instant now) {
        int purged = 0;
        try (DirectoryStream<Path> parts = Files.newDirectoryStream(storage.uploadsDir(), "*" + PART_SUFFIX)) {
            for (final Path part : parts) {
                final Optional<UUID> id = sessionIdOf(part);
                if (id.isEmpty() || busy.contains(id.get()) || sessions.existsById(id.get())) {
                    continue;
                }
                if (Files.getLastModifiedTime(part).toInstant().isAfter(now.minus(ORPHAN_MIN_AGE))) {
                    continue;
                }
                if (Files.deleteIfExists(part)) {
                    purged++;
                }
            }
        } catch (final IOException e) {
            log.warn("Could not sweep orphaned upload parts: {}", e.getMessage());
        }
        return purged;
    }

    private static Optional<UUID> sessionIdOf(final Path part) {
        final String name = part.getFileName().toString();
        try {
            return Optional.of(UUID.fromString(name.substring(0, name.length() - PART_SUFFIX.length())));
        } catch (final IllegalArgumentException e) {
            return Optional.empty();
        }
    }

    // ---------------------------------------------------------------- helpers

    private UploadSession findActive(final UUID ownerId, final UUID id) {
        final Instant now = Timestamps.now(clock);
        return sessions.findByIdAndOwnerId(id, ownerId)
                .filter(session -> !session.isExpired(now, ttl))
                .orElseThrow(() -> new NotFoundException("Upload session not found"));
    }

    private void acquire(final UUID ownerId, final UUID id) throws IOException {
        if (!busy.add(id)) {
            final UploadSession session = findActive(ownerId, id);
            throw new UploadSessionConflictException(dto(session), "Another request for this upload is in progress");
        }
    }

    private void discard(final UploadSession session) {
        transactions.executeWithoutResult(status -> sessions.deleteById(session.getId()));
        try {
            Files.deleteIfExists(storage.uploadPartPath(session.getId()));
        } catch (final IOException e) {
            log.warn("Could not delete part file of upload session {}: {}", session.getId(), e.getMessage());
        }
    }

    private UploadSessionDto dto(final UploadSession session) throws IOException {
        return dto(session, partLength(storage.uploadPartPath(session.getId())));
    }

    private UploadSessionDto dto(final UploadSession session, final long offset) {
        return UploadSessionDto.from(session, offset, ttl);
    }

    private static long partLength(final Path part) throws IOException {
        try {
            return Files.size(part);
        } catch (final NoSuchFileException e) {
            return 0L;
        }
    }
}
