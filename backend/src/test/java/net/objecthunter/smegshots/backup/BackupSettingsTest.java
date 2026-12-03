package net.objecthunter.smegshots.backup;

import java.time.DayOfWeek;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.List;
import java.util.Map;
import java.util.Set;

import net.objecthunter.smegshots.backup.BackupSettings.Destination;
import net.objecthunter.smegshots.backup.BackupSettings.DestinationType;
import net.objecthunter.smegshots.backup.BackupSettings.Schedule;
import net.objecthunter.smegshots.error.BadRequestException;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class BackupSettingsTest {

    private static final ZoneId BERLIN = ZoneId.of("Europe/Berlin");

    static Destination sftp() {
        return new Destination(DestinationType.SFTP, "u1.your-storagebox.de", 23, "u1", "smegshots", null, null, null, null, null,
                null, null, null, null);
    }

    static Destination s3(final String secret) {
        return new Destination(DestinationType.S3, null, null, null, "/photos/", "fsn1.your-objectstorage.com", "bucket", "fsn1",
                null, null, "KEYID", secret, null, null);
    }

    static BackupSettings with(final Destination destination, final String password) {
        return new BackupSettings(destination, password, null, null, null, null, null);
    }

    @Test
    void fillsDefaultsAndKeepsOnlyTheFieldsOfTheType() {
        final Destination mixed = new Destination(DestinationType.SFTP, " u1.your-storagebox.de ", null, "u1", "smegshots", "leftover",
                "leftover", null, null, null, "leftover", "leftover", null, null);

        final BackupSettings settings = BackupSettings.validated(with(mixed, "secret"), null);

        assertThat(settings.destination().host()).isEqualTo("u1.your-storagebox.de");
        assertThat(settings.destination().port()).isEqualTo(22);
        assertThat(settings.destination().endpoint()).isNull();
        assertThat(settings.destination().secretKey()).isNull();
        assertThat(settings.contents().database()).isTrue();
        assertThat(settings.contents().derivatives()).isTrue();
        assertThat(settings.schedule().enabled()).isFalse();
        assertThat(settings.retention().any()).isFalse();
        assertThat(settings.tuning().compression()).isEqualTo(BackupSettings.Compression.AUTO);
    }

    @Test
    void secretsLeftOutKeepTheirStoredValue() {
        final Destination first = new Destination(DestinationType.S3, null, null, null, null, "e.example", "b", null, null, null,
                "id", "s3-secret", Map.of("AWS_SESSION_TOKEN", "token"), List.of("s3.bucket-lookup=path"));
        final BackupSettings stored = BackupSettings.validated(with(first, "repo-password"), null);
        final Destination again = new Destination(DestinationType.S3, null, null, null, null, "e.example", "b", null, null, null,
                "id", " ", Map.of("AWS_SESSION_TOKEN", ""), List.of());

        final BackupSettings updated = BackupSettings.validated(with(again, null), stored);

        assertThat(updated.password()).isEqualTo("repo-password");
        assertThat(updated.destination().secretKey()).isEqualTo("s3-secret");
        assertThat(updated.destination().environment()).containsEntry("AWS_SESSION_TOKEN", "token");
    }

    @Test
    void secretsDoNotCarryOverToAnotherKindOfDestination() {
        final BackupSettings stored = BackupSettings.validated(with(s3("s3-secret"), "repo-password"), null);
        final Destination b2 = new Destination(DestinationType.B2, null, null, null, null, null, "bucket", null, null, null, "id", null,
                null, null);

        assertThatThrownBy(() -> BackupSettings.validated(with(b2, null), stored))
                .isInstanceOf(BadRequestException.class).hasMessageContaining("application key");
    }

    @Test
    void whatClientsSeeHasNoSecretValues() {
        final Destination destination = new Destination(DestinationType.S3, null, null, null, null, "e.example", "b", null, null, null,
                "id", "s3-secret", Map.of("AWS_SESSION_TOKEN", "token"), null);

        final BackupSettings shown = BackupSettings.validated(with(destination, "repo-password"), null).withoutSecrets();

        assertThat(shown.password()).isNull();
        assertThat(shown.destination().secretKey()).isNull();
        assertThat(shown.destination().accessKey()).isEqualTo("id");
        assertThat(shown.destination().environment()).containsExactly(Map.entry("AWS_SESSION_TOKEN", ""));
    }

    @Test
    void rejectsWhatWouldBreakARun() {
        assertThatThrownBy(() -> BackupSettings.validated(with(sftp(), " "), null)).hasMessageContaining("encryption password");
        assertThatThrownBy(() -> BackupSettings.validated(with(null, "x"), null)).isInstanceOf(BadRequestException.class);
        final Destination dashHost = new Destination(DestinationType.SFTP, "-oProxyCommand=evil", 22, "u", "p", null, null, null, null,
                null, null, null, null, null);
        assertThatThrownBy(() -> BackupSettings.validated(with(dashHost, "x"), null)).hasMessageContaining("host");
        final Destination reserved = new Destination(DestinationType.LOCAL, null, null, null, "/mnt/backup", null, null, null, null, null,
                null, null, Map.of("RESTIC_PASSWORD", "other"), null);
        assertThatThrownBy(() -> BackupSettings.validated(with(reserved, "x"), null)).hasMessageContaining("set by the server");
        final Destination option = new Destination(DestinationType.LOCAL, null, null, null, "/mnt/backup", null, null, null, null, null,
                null, null, null, List.of("--password-file=/etc/passwd"));
        assertThatThrownBy(() -> BackupSettings.validated(with(option, "x"), null)).hasMessageContaining("Options look like");
        final Destination relative = new Destination(DestinationType.LOCAL, null, null, null, "backup", null, null, null, null, null,
                null, null, null, null);
        assertThatThrownBy(() -> BackupSettings.validated(with(relative, "x"), null)).hasMessageContaining("absolute");
        final BackupSettings badTime = new BackupSettings(sftp(), "x", null, new Schedule(true, "25:00", Set.of()), null, null, null);
        assertThatThrownBy(() -> BackupSettings.validated(badTime, null)).hasMessageContaining("03:00");
    }

    @Test
    void scheduleFindsTheNextAndThePreviousRun() {
        final Schedule nightly = new Schedule(true, "03:00", Set.of());
        final ZonedDateTime fridayNoon = ZonedDateTime.of(2026, 11, 27, 12, 0, 0, 0, BERLIN);

        assertThat(nightly.next(fridayNoon)).isEqualTo(ZonedDateTime.of(2026, 11, 28, 3, 0, 0, 0, BERLIN));
        assertThat(nightly.previous(fridayNoon)).isEqualTo(ZonedDateTime.of(2026, 11, 27, 3, 0, 0, 0, BERLIN));
        assertThat(nightly.next(fridayNoon.withHour(1))).isEqualTo(ZonedDateTime.of(2026, 11, 27, 3, 0, 0, 0, BERLIN));
        // Exactly at the run time the next one is tomorrow's.
        assertThat(nightly.next(fridayNoon.withHour(3))).isEqualTo(ZonedDateTime.of(2026, 11, 28, 3, 0, 0, 0, BERLIN));

        final Schedule sundays = new Schedule(true, "03:00", Set.of(DayOfWeek.SUNDAY));
        assertThat(sundays.next(fridayNoon)).isEqualTo(ZonedDateTime.of(2026, 11, 29, 3, 0, 0, 0, BERLIN));
        assertThat(sundays.previous(fridayNoon)).isEqualTo(ZonedDateTime.of(2026, 11, 22, 3, 0, 0, 0, BERLIN));

        assertThat(new Schedule(false, "03:00", Set.of()).next(fridayNoon)).isNull();
    }

    @Test
    void everyDayOfTheWeekIsStoredAsNoRestriction() {
        final BackupSettings all = new BackupSettings(sftp(), "x", null, new Schedule(true, "03:00", Set.of(DayOfWeek.values())), null,
                null, null);

        assertThat(BackupSettings.validated(all, null).schedule().days()).isEmpty();
    }
}
