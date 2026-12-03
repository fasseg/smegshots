package net.objecthunter.smegshots.backup;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class DatabaseDumpTest {

    @Test
    void readsHostPortAndDatabaseFromTheJdbcUrl() {
        assertThat(DatabaseDump.Target.of("jdbc:postgresql://db:5433/smegshots?sslmode=require", "u"))
                .isEqualTo(new DatabaseDump.Target("db", "5433", "smegshots"));
        assertThat(DatabaseDump.Target.of("jdbc:postgresql://localhost/photos", "u"))
                .isEqualTo(new DatabaseDump.Target("localhost", "5432", "photos"));
        assertThat(DatabaseDump.Target.of("jdbc:postgresql://[::1]:5434/photos", "u"))
                .isEqualTo(new DatabaseDump.Target("::1", "5434", "photos"));
        assertThat(DatabaseDump.Target.of("jdbc:postgresql://one:1,two:2/photos", "u"))
                .isEqualTo(new DatabaseDump.Target("one", "1", "photos"));
        assertThat(DatabaseDump.Target.of("jdbc:postgresql:photos", "u")).isEqualTo(new DatabaseDump.Target("localhost", "5432", "photos"));
        assertThat(DatabaseDump.Target.of("jdbc:postgresql://db/", "smeg")).isEqualTo(new DatabaseDump.Target("db", "5432", "smeg"));
    }

    @Test
    void refusesOtherDatabases() {
        assertThatThrownBy(() -> DatabaseDump.Target.of("jdbc:h2:mem:test", "u")).isInstanceOf(BackupException.class);
    }
}
