package net.objecthunter.smegshots;

import java.io.File;
import java.io.IOException;

import io.zonky.test.db.postgres.embedded.EmbeddedPostgres;
import javax.sql.DataSource;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;

/** Real PostgreSQL for tests without Docker. Binaries unpack under the home directory because /tmp may be noexec. */
@TestConfiguration(proxyBeanMethods = false)
public class EmbeddedPostgresConfig {

    @Bean(destroyMethod = "close")
    public EmbeddedPostgres embeddedPostgres() throws IOException {
        final File workDir = new File(System.getProperty("user.home"), ".cache/smegshots-embedded-pg");
        workDir.mkdirs();
        return EmbeddedPostgres.builder()
                .setOverrideWorkingDirectory(workDir)
                .start();
    }

    @Bean
    @Primary
    public DataSource dataSource(final EmbeddedPostgres postgres) {
        return postgres.getPostgresDatabase();
    }
}
