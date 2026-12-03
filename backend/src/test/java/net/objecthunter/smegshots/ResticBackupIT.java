package net.objecthunter.smegshots;

import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.stream.Stream;

import com.jayway.jsonpath.JsonPath;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIf;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Backs up to a local repository with the real restic and restores from it. Runs only where restic is installed. The
 * database dump is left out: the tests' embedded database is not at the address pg_dump would be given.
 */
@EnabledIf("resticInstalled")
class ResticBackupIT extends IntegrationTestBase {

    private static final String PASSWORD = "correct horse battery staple";

    static boolean resticInstalled() {
        return Stream.of(System.getenv().getOrDefault("PATH", "").split(File.pathSeparator))
                .anyMatch(dir -> Files.isExecutable(Path.of(dir, "restic")));
    }

    @Test
    void backsUpEncryptedAndRestoresTheSameBytes() throws Exception {
        final String admin = loginAsAdmin();
        final Path repository = Files.createTempDirectory("smegshots-restic-repo-");
        final Path original = storageRoot().resolve("originals/restic-it/photo.bin");
        Files.createDirectories(original.getParent());
        Files.writeString(original, "plain text that must not be readable in the repository ".repeat(200));
        Files.createDirectories(storageRoot().resolve("derivatives/restic-it"));
        Files.writeString(storageRoot().resolve("derivatives/restic-it/thumb.jpg"), "regenerable");

        mockMvc.perform(put("/api/v1/admin/backup").header(HttpHeaders.AUTHORIZATION, "Bearer " + admin)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"destination":{"type":"LOCAL","path":"%s"},"password":"%s",
                                "contents":{"database":false,"derivatives":false,"libraryIds":[],"excludes":[]},
                                "retention":{"keepLast":1,"prune":true},
                                "check":{"enabled":false,"day":"SUNDAY","readDataPercent":100}}""".formatted(repository, PASSWORD)))
                .andExpect(status().isOk());
        mockMvc.perform(post("/api/v1/admin/backup/test").header(HttpHeaders.AUTHORIZATION, "Bearer " + admin))
                .andExpect(jsonPath("$.ok").value(true))
                .andExpect(jsonPath("$.repositoryExists").value(false));

        // Twice: the first run creates the repository, the second lets the keep rule remove the first snapshot.
        for (int run = 0; run < 2; run++) {
            mockMvc.perform(post("/api/v1/admin/backup/run").header(HttpHeaders.AUTHORIZATION, "Bearer " + admin)).andExpect(status().isAccepted());
            waitUntilIdle(admin);
            mockMvc.perform(get("/api/v1/admin/backup").header(HttpHeaders.AUTHORIZATION, "Bearer " + admin))
                    .andExpect(jsonPath("$.status.lastBackupOk").value(true));
        }
        mockMvc.perform(get("/api/v1/admin/backup/snapshots?refresh=true").header(HttpHeaders.AUTHORIZATION, "Bearer " + admin))
                .andExpect(jsonPath("$.length()").value(1));
        mockMvc.perform(post("/api/v1/admin/backup/test").header(HttpHeaders.AUTHORIZATION, "Bearer " + admin))
                .andExpect(jsonPath("$.repositoryExists").value(true));

        mockMvc.perform(post("/api/v1/admin/backup/check").header(HttpHeaders.AUTHORIZATION, "Bearer " + admin)).andExpect(status().isAccepted());
        waitUntilIdle(admin);
        mockMvc.perform(get("/api/v1/admin/backup").header(HttpHeaders.AUTHORIZATION, "Bearer " + admin))
                .andExpect(jsonPath("$.status.lastCheckOk").value(true))
                .andExpect(jsonPath("$.status.repositoryBytes").isNumber());

        // Nothing in the repository is readable without the password.
        try (Stream<Path> files = Files.walk(repository)) {
            for (final Path file : files.filter(Files::isRegularFile).toList()) {
                assertThat(new String(Files.readAllBytes(file), java.nio.charset.StandardCharsets.ISO_8859_1)).doesNotContain("plain text that must not");
            }
        }

        final Path restored = Files.createTempDirectory("smegshots-restic-restore-");
        final ProcessBuilder restore = new ProcessBuilder("restic", "-r", repository.toString(), "restore", "latest", "--target", restored.toString())
                .inheritIO();
        restore.environment().put("RESTIC_PASSWORD", PASSWORD);
        assertThat(restore.start().waitFor()).isZero();
        assertThat(restored.resolve(original.toString().substring(1))).hasSameBinaryContentAs(original);
        assertThat(restored.resolve(storageRoot().toString().substring(1)).resolve("derivatives")).doesNotExist();
    }

    private void waitUntilIdle(final String admin) throws Exception {
        for (int attempt = 0; attempt < 1200; attempt++) {
            final List<Object> active = JsonPath.read(mockMvc.perform(get("/api/v1/admin/jobs").header(HttpHeaders.AUTHORIZATION, "Bearer " + admin))
                    .andReturn().getResponse().getContentAsString(),
                    "$[?(@.kind in ['BACKUP','BACKUP_CHECK'] && (@.state == 'RUNNING' || (@.state == 'SCHEDULED' && @.scheduledFor == null)))]");
            final String body = mockMvc.perform(get("/api/v1/admin/backup").header(HttpHeaders.AUTHORIZATION, "Bearer " + admin))
                    .andReturn().getResponse().getContentAsString();
            if (active.isEmpty() && JsonPath.read(body, "$.status.running") == null) {
                return;
            }
            Thread.sleep(100);
        }
        throw new AssertionError("The backup did not finish");
    }
}
