package net.objecthunter.smegshots.backup;

import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import net.objecthunter.smegshots.backup.BackupSettings.Check;
import net.objecthunter.smegshots.backup.BackupSettings.Compression;
import net.objecthunter.smegshots.backup.BackupSettings.Destination;
import net.objecthunter.smegshots.backup.BackupSettings.DestinationType;
import net.objecthunter.smegshots.backup.BackupSettings.Retention;
import net.objecthunter.smegshots.backup.BackupSettings.Tuning;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class ResticCommandsTest {

    private static final BackupPaths PATHS = new BackupPaths(Path.of("/srv/smeg shots"));

    private static Destination destination(final DestinationType type, final String path) {
        return new Destination(type, "u1.your-storagebox.de", 23, "u1", path, "fsn1.your-objectstorage.com", "bucket", "fsn1",
                "https://backup.example:8000/smeg", "rclone:remote:photos", "KEYID", "SECRET", Map.of(), List.of());
    }

    private static ResticCommands commands(final Destination destination) {
        return new ResticCommands("restic", BackupSettings.validated(BackupSettingsTest.with(destination, "pw"), null), PATHS);
    }

    @Test
    void buildsTheRepositoryOfEveryKindOfDestination() {
        assertThat(ResticCommands.repository(destination(DestinationType.SFTP, "smegshots")))
                .isEqualTo("sftp://u1@u1.your-storagebox.de:23/smegshots");
        assertThat(ResticCommands.repository(destination(DestinationType.SFTP, "/srv/restic")))
                .isEqualTo("sftp://u1@u1.your-storagebox.de:23//srv/restic");
        assertThat(ResticCommands.repository(destination(DestinationType.S3, "photos")))
                .isEqualTo("s3:https://fsn1.your-objectstorage.com/bucket/photos");
        assertThat(ResticCommands.repository(destination(DestinationType.S3, null)))
                .isEqualTo("s3:https://fsn1.your-objectstorage.com/bucket");
        assertThat(ResticCommands.repository(destination(DestinationType.B2, "photos"))).isEqualTo("b2:bucket:photos");
        assertThat(ResticCommands.repository(destination(DestinationType.B2, null))).isEqualTo("b2:bucket");
        assertThat(ResticCommands.repository(destination(DestinationType.REST, null))).isEqualTo("rest:https://backup.example:8000/smeg");
        assertThat(ResticCommands.repository(destination(DestinationType.LOCAL, "/mnt/usb/restic"))).isEqualTo("/mnt/usb/restic");
        assertThat(ResticCommands.repository(destination(DestinationType.CUSTOM, null))).isEqualTo("rclone:remote:photos");
    }

    @Test
    void anIpv6HostGoesInBrackets() {
        final Destination v6 = new Destination(DestinationType.SFTP, "2001:db8::1", 22, "u", "repo", null, null, null, null, null, null,
                null, Map.of(), List.of());

        assertThat(ResticCommands.repository(v6)).isEqualTo("sftp://u@[2001:db8::1]:22/repo");
    }

    @Test
    void secretsAndTheRepositoryTravelInTheEnvironment() {
        final ResticCommands s3 = commands(destination(DestinationType.S3, null));

        assertThat(s3.environment())
                .containsEntry("RESTIC_REPOSITORY", "s3:https://fsn1.your-objectstorage.com/bucket")
                .containsEntry("RESTIC_PASSWORD", "pw")
                .containsEntry("RESTIC_CACHE_DIR", "/srv/smeg shots/backup/cache")
                .containsEntry("AWS_ACCESS_KEY_ID", "KEYID")
                .containsEntry("AWS_SECRET_ACCESS_KEY", "SECRET")
                .containsEntry("AWS_DEFAULT_REGION", "fsn1");
        assertThat(String.join(" ", s3.probe())).doesNotContain("pw").doesNotContain("SECRET").doesNotContain("bucket");
        assertThat(commands(destination(DestinationType.B2, null)).environment())
                .containsEntry("B2_ACCOUNT_ID", "KEYID").containsEntry("B2_ACCOUNT_KEY", "SECRET");
        assertThat(commands(destination(DestinationType.REST, null)).environment())
                .containsEntry("RESTIC_REST_USERNAME", "KEYID").containsEntry("RESTIC_REST_PASSWORD", "SECRET");
    }

    @Test
    void sftpLogsInWithTheServersOwnKeyAndNeverPrompts() {
        final List<String> probe = commands(destination(DestinationType.SFTP, "smegshots")).probe();

        assertThat(probe).startsWith("restic", "-o");
        assertThat(probe.get(2))
                .startsWith("sftp.args=-i '/srv/smeg shots/backup/ssh/id_ed25519' ")
                .contains("-o BatchMode=yes")
                .contains("-o IdentitiesOnly=yes")
                .contains("-o StrictHostKeyChecking=accept-new")
                .contains("-o 'UserKnownHostsFile=/srv/smeg shots/backup/ssh/known_hosts'");
        assertThat(probe).endsWith("cat", "config", "--no-lock");
    }

    @Test
    void theAdminsOwnSshOptionsReplaceTheServers() {
        final Destination own = new Destination(DestinationType.SFTP, "host", 22, "u", "repo", null, null, null, null, null, null, null,
                Map.of(), List.of("sftp.args=-i /home/me/.ssh/id"));

        assertThat(commands(own).probe()).containsExactly("restic", "-o", "sftp.args=-i /home/me/.ssh/id", "cat", "config", "--no-lock");
    }

    @Test
    void backupTagsItsSnapshotsAndKeepsPathsApartFromOptions() {
        final BackupSettings settings = new BackupSettings(destination(DestinationType.LOCAL, "/mnt/usb"), "pw", null, null, null, null,
                new Tuning(2048, Compression.MAX));
        final ResticCommands restic = new ResticCommands("/usr/bin/restic", BackupSettings.validated(settings, null), PATHS);

        assertThat(restic.backup(List.of(Path.of("/srv/data"), Path.of("/srv/library")), List.of("/srv/data/tmp", "*.bak")))
                .containsExactly("/usr/bin/restic", "backup", "--json", "--host", "smegshots", "--tag", "smegshots",
                        "--exclude", "/srv/data/tmp", "--exclude", "*.bak", "--limit-upload", "2048", "--compression", "max",
                        "--", "/srv/data", "/srv/library");
    }

    @Test
    void forgetAppliesTheKeepRulesToAllOfTheServersSnapshotsAsOneSeries() {
        final BackupSettings settings = new BackupSettings(destination(DestinationType.LOCAL, "/mnt/usb"), "pw", null, null,
                new Retention(null, 7, 4, 12, null, true), new Check(true, null, 5), null);
        final ResticCommands restic = new ResticCommands("restic", BackupSettings.validated(settings, null), PATHS);

        assertThat(restic.forget()).containsExactly("restic", "forget", "--json", "--tag", "smegshots", "--group-by", "",
                "--keep-daily", "7", "--keep-weekly", "4", "--keep-monthly", "12", "--prune");
        assertThat(restic.check()).containsExactly("restic", "check", "--read-data-subset", "5%");
    }
}
