package net.objecthunter.smegshots.user;

import java.io.IOException;
import java.nio.file.FileStore;
import java.nio.file.Files;
import java.util.List;
import java.util.UUID;

import net.objecthunter.smegshots.asset.AssetRepository;
import net.objecthunter.smegshots.asset.AssetSource;
import net.objecthunter.smegshots.asset.AssetStatus;
import net.objecthunter.smegshots.edit.AssetEditRepository;
import net.objecthunter.smegshots.library.ExternalLibraryRepository;
import net.objecthunter.smegshots.media.MediaKind;
import net.objecthunter.smegshots.media.StorageLayout;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class StatsService {

    private static final Logger log = LoggerFactory.getLogger(StatsService.class);

    private final AssetRepository assets;
    private final AssetEditRepository edits;
    private final ExternalLibraryRepository libraries;
    private final StorageLayout storage;
    private final ServerAddresses serverAddresses;

    public StatsService(
            final AssetRepository assets,
            final AssetEditRepository edits,
            final ExternalLibraryRepository libraries,
            final StorageLayout storage,
            final ServerAddresses serverAddresses) {
        this.assets = assets;
        this.edits = edits;
        this.libraries = libraries;
        this.storage = storage;
        this.serverAddresses = serverAddresses;
    }

    @Transactional(readOnly = true)
    public StatsDto forUser(final UUID userId) {
        long photos = 0;
        long videos = 0;
        long trashed = 0;
        long hidden = 0;
        long uploadedBytes = 0;
        long externalBytes = 0;
        for (final AssetRepository.Aggregate row : assets.aggregateByOwner(userId)) {
            if (row.status() == AssetStatus.TRASHED) {
                trashed += row.count();
            } else if (row.hidden()) {
                hidden += row.count();
            } else if (row.mediaKind() == MediaKind.VIDEO) {
                videos += row.count();
            } else {
                photos += row.count();
            }
            if (row.source() == AssetSource.EXTERNAL) {
                externalBytes += row.bytes();
            } else {
                uploadedBytes += row.bytes();
            }
        }
        // Saved edits are stored on the server, whatever the asset's source.
        uploadedBytes += edits.totalBytesByOwner(userId);
        final List<StatsDto.LibrarySummary> own = libraries.findAllByOwnerIdOrderByNameAsc(userId).stream()
                .map(l -> StatsDto.LibrarySummary.builder()
                        .id(l.getId())
                        .name(l.getName())
                        .path(l.getPath())
                        .fileCount(l.getFileCount())
                        .lastScanFinishedAt(l.getLastScanFinishedAt())
                        .lastScanError(l.getLastScanError())
                        .build())
                .toList();
        long total = 0;
        long free = 0;
        try {
            final FileStore store = Files.getFileStore(storage.root());
            total = store.getTotalSpace();
            free = store.getUsableSpace();
        } catch (final IOException e) {
            log.warn("Cannot read disk usage of {}: {}", storage.root(), e.getMessage());
        }
        return StatsDto.builder()
                .photos(photos)
                .videos(videos)
                .trashed(trashed)
                .hidden(hidden)
                .uploadedBytes(uploadedBytes)
                .externalBytes(externalBytes)
                .storageTotalBytes(total)
                .storageFreeBytes(free)
                .libraries(own)
                .server(serverAddresses.describe())
                .build();
    }
}
