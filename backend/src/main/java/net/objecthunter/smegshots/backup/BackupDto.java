package net.objecthunter.smegshots.backup;

import java.time.Instant;

/**
 * The backup as the admin page shows it. {@code settings} is null until something was saved and never carries secret
 * values; {@code passwordSet} and {@code secretKeySet} say whether one is stored.
 */
public record BackupDto(BackupSettings settings, boolean passwordSet, boolean secretKeySet, Status status) {

    /**
     * {@code resticVersion} is null when restic cannot be run on the server. {@code running} is null while idle.
     * {@code nextRunAt} is the next scheduled backup. The {@code last…} fields are null until there was such a run;
     * a backup that left files out is {@code lastBackupOk} with the reason in its message.
     */
    public record Status(
            String resticVersion,
            Running running,
            Instant nextRunAt,
            Instant lastBackupStartedAt,
            Instant lastBackupFinishedAt,
            Boolean lastBackupOk,
            String lastBackupMessage,
            Instant lastSuccessAt,
            Instant lastCheckFinishedAt,
            Boolean lastCheckOk,
            String lastCheckMessage,
            Long repositoryBytes) {
    }

    /** What is happening now; the counters are null outside the upload phase. */
    public record Running(
            Kind kind,
            String phase,
            Instant startedAt,
            Double percent,
            Long filesDone,
            Long totalFiles,
            Long bytesDone,
            Long totalBytes,
            Long secondsRemaining) {

        public enum Kind { BACKUP, CHECK }
    }

    /** Result of trying the saved destination and password. */
    public record ConnectionTest(boolean ok, boolean repositoryExists, String message) {
    }

    public record SshKey(String publicKey) {
    }
}
