package net.objecthunter.smegshots;

import java.io.File;
import java.io.IOException;

import io.zonky.test.db.postgres.embedded.EmbeddedPostgres;
import javax.sql.DataSource;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;

/** Embedded PostgreSQL for the dev launcher; unlike the test database it keeps its data in backend/data/dev-postgres. */
@TestConfiguration(proxyBeanMethods = false)
public class DevPostgresConfig {

    @Bean(destroyMethod = "close")
    public EmbeddedPostgres embeddedPostgres() throws IOException {
        final File workDir = new File(System.getProperty("user.home"), ".cache/smegshots-embedded-pg");
        final File dataDir = new File("data/dev-postgres");
        workDir.mkdirs();
        dataDir.mkdirs();
        return EmbeddedPostgres.builder()
                .setOverrideWorkingDirectory(workDir)
                .setDataDirectory(dataDir)
                .setCleanDataDirectory(false)
                .start();
    }

    @Bean
    @Primary
    public DataSource dataSource(final EmbeddedPostgres postgres) {
        return postgres.getPostgresDatabase();
    }
}
