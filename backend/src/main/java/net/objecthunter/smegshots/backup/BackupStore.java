package net.objecthunter.smegshots.backup;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Optional;

import net.objecthunter.smegshots.common.Timestamps;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import tools.jackson.databind.json.JsonMapper;

/** The single row holding the backup settings and how the last runs went. */
@Component
public class BackupStore {

    private static final int MAX_MESSAGE = 2000;

    private final JdbcTemplate jdbc;
    private final JsonMapper json;
    private final Clock clock;

    public BackupStore(final JdbcTemplate jdbc, final JsonMapper json, final Clock clock) {
        this.jdbc = jdbc;
        this.json = json;
        this.clock = clock;
    }

    /** Outcome of the last runs; every field is null until there was one. */
    public record Status(
            Instant lastBackupStartedAt,
            Instant lastBackupFinishedAt,
            Boolean lastBackupOk,
            String lastBackupMessage,
            Instant lastSuccessAt,
            Instant lastCheckFinishedAt,
            Boolean lastCheckOk,
            String lastCheckMessage,
            Long repositoryBytes) {

        public static final Status NONE = new Status(null, null, null, null, null, null, null, null, null);
    }

    public Optional<BackupSettings> settings() {
        final List<String> rows = jdbc.queryForList("select settings from backup_settings where id = 1", String.class);
        return rows.stream().findFirst().map(text -> json.readValue(text, BackupSettings.class));
    }

    public void save(final BackupSettings settings) {
        jdbc.update("""
                insert into backup_settings (id, settings, updated_at) values (1, ?, ?)
                on conflict (id) do update set settings = excluded.settings, updated_at = excluded.updated_at""",
                json.writeValueAsString(settings), Timestamp.from(Timestamps.now(clock)));
    }

    public Status status() {
        return jdbc.query("""
                select last_backup_started_at, last_backup_finished_at, last_backup_ok, last_backup_message, last_success_at,
                       last_check_finished_at, last_check_ok, last_check_message, repository_bytes
                from backup_settings where id = 1""", (row, index) -> status(row)).stream().findFirst().orElse(Status.NONE);
    }

    public void backupStarted(final Instant at) {
        jdbc.update("update backup_settings set last_backup_started_at = ? where id = 1", Timestamp.from(at));
    }

    public void backupFinished(final boolean ok, final String message) {
        final Timestamp now = Timestamp.from(Timestamps.now(clock));
        jdbc.update("""
                update backup_settings set last_backup_finished_at = ?, last_backup_ok = ?, last_backup_message = ?,
                       last_success_at = case when ? then ? else last_success_at end
                where id = 1""", now, ok, shortened(message), ok, now);
    }

    public void checkFinished(final boolean ok, final String message) {
        jdbc.update("update backup_settings set last_check_finished_at = ?, last_check_ok = ?, last_check_message = ? where id = 1",
                Timestamp.from(Timestamps.now(clock)), ok, shortened(message));
    }

    public void repositoryBytes(final long bytes) {
        jdbc.update("update backup_settings set repository_bytes = ? where id = 1", bytes);
    }

    private static Status status(final ResultSet row) throws SQLException {
        return new Status(
                instant(row, "last_backup_started_at"),
                instant(row, "last_backup_finished_at"),
                row.getObject("last_backup_ok", Boolean.class),
                row.getString("last_backup_message"),
                instant(row, "last_success_at"),
                instant(row, "last_check_finished_at"),
                row.getObject("last_check_ok", Boolean.class),
                row.getString("last_check_message"),
                row.getObject("repository_bytes", Long.class));
    }

    private static Instant instant(final ResultSet row, final String column) throws SQLException {
        final Timestamp value = row.getTimestamp(column);
        return value == null ? null : value.toInstant();
    }

    private static String shortened(final String message) {
        return message == null || message.length() <= MAX_MESSAGE ? message : message.substring(0, MAX_MESSAGE - 1) + "…";
    }
}
