package net.objecthunter.smegshots.backup;

import java.io.IOException;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.Duration;
import java.util.List;
import java.util.Map;

import net.objecthunter.smegshots.config.SmegshotsProperties;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/**
 * Writes the server's database to a file with pg_dump, in the custom format without compression: pg_restore reads
 * it, and restic can still deduplicate and compress it from one night to the next.
 */
@Component
public class DatabaseDump {

    private static final Duration TIMEOUT = Duration.ofHours(2);

    private final ToolRunner tools;
    private final String pgDump;
    private final String url;
    private final String user;
    private final String password;

    public DatabaseDump(
            final ToolRunner tools,
            final SmegshotsProperties properties,
            @Value("${spring.datasource.url}") final String url,
            @Value("${spring.datasource.username:}") final String user,
            @Value("${spring.datasource.password:}") final String password) {
        this.tools = tools;
        this.pgDump = properties.backup().pgDumpPath();
        this.url = url;
        this.user = user;
        this.password = password;
    }

    /** Where a {@code jdbc:postgresql:} URL points; of several hosts the first, a dump needs only one. */
    record Target(String host, String port, String database) {

        static Target of(final String url, final String user) {
            final String prefix = "jdbc:postgresql:";
            if (url == null || !url.startsWith(prefix)) {
                throw new BackupException("Cannot dump the database: not a PostgreSQL address");
            }
            String rest = url.substring(prefix.length());
            final int query = rest.indexOf('?');
            if (query >= 0) {
                rest = rest.substring(0, query);
            }
            String host = "localhost";
            String port = "5432";
            if (rest.startsWith("//")) {
                final int slash = rest.indexOf('/', 2);
                final String first = (slash < 0 ? rest.substring(2) : rest.substring(2, slash)).split(",")[0];
                rest = slash < 0 ? "" : rest.substring(slash + 1);
                // An IPv6 address comes in brackets, so its colons are not the port's.
                final int colon = first.lastIndexOf(':');
                final boolean hasPort = colon > first.lastIndexOf(']');
                final String name = (hasPort ? first.substring(0, colon) : first).replaceAll("^\\[|]$", "");
                if (!name.isEmpty()) {
                    host = name;
                }
                if (hasPort) {
                    port = first.substring(colon + 1);
                }
            }
            final String database = URLDecoder.decode(rest.replaceAll("^/+", ""), StandardCharsets.UTF_8);
            return new Target(host, port, database.isEmpty() ? user : database);
        }
    }

    /** Replaces {@code target} with a fresh dump; a failed dump leaves the previous file alone. */
    public void writeTo(final Path target, final ToolRunner.Handle handle) {
        final Target db = Target.of(url, user);
        final Path partial = target.resolveSibling(target.getFileName() + ".part");
        try {
            Files.createDirectories(target.getParent());
            final List<String> command = List.of(pgDump, "--format=custom", "--compress=0", "--no-password",
                    "--host", db.host(),
                    "--port", db.port(),
                    "--username", user,
                    "--file", partial.toString(),
                    "--dbname", db.database());
            final ToolRunner.Result result = tools.run(command, Map.of("PGPASSWORD", password), null, TIMEOUT, handle);
            if (!result.success()) {
                throw new BackupException("Database dump failed: " + ResticOutput.lastLines(result.errors(), 3));
            }
            Files.move(partial, target, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
        } catch (final IOException e) {
            throw new BackupException("Cannot write the database dump: " + e.getMessage(), e);
        } finally {
            try {
                Files.deleteIfExists(partial);
            } catch (final IOException e) {
                // A leftover part file is overwritten by the next dump.
            }
        }
    }
}
