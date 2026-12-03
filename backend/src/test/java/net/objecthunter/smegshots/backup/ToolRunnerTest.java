package net.objecthunter.smegshots.backup;

import java.time.Duration;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ToolRunnerTest {

    private final ToolRunner tools = new ToolRunner();

    @Test
    void theServersOwnSettingsStayOutOfTheToolsEnvironment() {
        final Map<String, String> environment = new HashMap<>(Map.of(
                "PATH", "/usr/bin", "HOME", "/var/lib/smegshots", "SMEGSHOTS_DB_PASSWORD", "db-secret",
                "SMEGSHOTS_ADMIN_PASSWORD", "admin-secret", "SPRING_DATASOURCE_PASSWORD", "db-secret"));

        ToolRunner.prepare(environment, Map.of("RESTIC_PASSWORD", "repo-secret"));

        assertThat(environment).containsOnlyKeys("PATH", "HOME", "RESTIC_PASSWORD");
    }

    @Test
    void passesVariablesStreamsLinesAndReportsTheExitCode() {
        final List<String> lines = new ArrayList<>();

        final ToolRunner.Result result = tools.run(List.of("sh", "-c", "echo \"one $GREETING\"; echo two; echo oops >&2; exit 3"),
                Map.of("GREETING", "hello"), lines::add, Duration.ofSeconds(30), null);

        assertThat(lines).containsExactly("one hello", "two");
        assertThat(result.exitCode()).isEqualTo(3);
        assertThat(result.success()).isFalse();
        assertThat(result.output()).containsExactly("one hello", "two");
        assertThat(result.errors()).containsExactly("oops");
    }

    @Test
    void aMissingProgramIsNamedForTheAdmin() {
        assertThatThrownBy(() -> tools.run(List.of("/nonexistent/restic", "version"), Map.of(), null, Duration.ofSeconds(5), null))
                .isInstanceOf(BackupException.class)
                .hasMessageStartingWith("Cannot run /nonexistent/restic: is it installed on the server?");
    }

    @Test
    void stopsAProgramThatTakesTooLongOrIsCancelled() throws Exception {
        assertThatThrownBy(() -> tools.run(List.of("sleep", "30"), Map.of(), null, Duration.ofMillis(200), null))
                .isInstanceOf(BackupException.class).hasMessageContaining("did not finish");

        final ToolRunner.Handle handle = new ToolRunner.Handle();
        final Thread canceller = Thread.ofVirtual().start(() -> {
            try {
                Thread.sleep(300);
            } catch (final InterruptedException e) {
                Thread.currentThread().interrupt();
            }
            handle.stop();
        });
        final long started = System.nanoTime();
        final ToolRunner.Result stopped = tools.run(List.of("sleep", "30"), Map.of(), null, null, handle);
        canceller.join();

        assertThat(stopped.success()).isFalse();
        assertThat(Duration.ofNanos(System.nanoTime() - started)).isLessThan(Duration.ofSeconds(10));
        assertThatThrownBy(() -> tools.run(List.of("true"), Map.of(), null, null, handle)).hasMessage("Cancelled");
    }
}
