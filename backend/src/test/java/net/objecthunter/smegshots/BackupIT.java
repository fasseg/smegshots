package net.objecthunter.smegshots;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermissions;
import java.util.List;

import com.jayway.jsonpath.JsonPath;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * The backup flow against stand-ins for restic and pg_dump that record how they were called and answer like the real
 * programs' documented output. {@link ResticBackupIT} runs the same service against a real restic.
 */
class BackupIT extends IntegrationTestBase {

    private static final Path TOOLS;
    private static final Path CALLS;
    private static final Path ENVIRONMENT;
    private static final Path INITIALIZED;

    private static final String RESTIC = """
            #!/usr/bin/env bash
            # Stand-in for restic: records the call and answers like the documented output.
            dir="$(cd "$(dirname "$0")" && pwd)"
            printf '%s\\n' "$*" >> "$dir/calls.log"
            args=("$@")
            i=0
            command=""
            while [ "$i" -lt "${#args[@]}" ]; do
              if [ "${args[$i]}" = "-o" ]; then i=$((i + 2)); else command="${args[$i]}"; break; fi
            done
            printf '%s repository=%s password=%s cache=%s key=%s\\n' "$command" "$RESTIC_REPOSITORY" "$RESTIC_PASSWORD" \\
              "$RESTIC_CACHE_DIR" "$AWS_SECRET_ACCESS_KEY" >> "$dir/environment.log"
            case "$command" in
              version) echo "restic 0.18.1 compiled with go1.24.4 on linux/amd64" ;;
              cat)
                if [ "$RESTIC_PASSWORD" = "wrong-password" ]; then
                  echo '{"message_type":"exit_error","code":12,"message":"Fatal: wrong password or no key found"}' >&2
                  exit 12
                fi
                if [ ! -f "$dir/initialized" ]; then
                  echo '{"message_type":"exit_error","code":10,"message":"Fatal: repository does not exist: unable to open config file"}' >&2
                  exit 10
                fi
                echo '{"version":2,"id":"repo","chunker_polynomial":"25b468838dcb75"}' ;;
              init) touch "$dir/initialized"; echo "created restic repository repo" ;;
              unlock) ;;
              backup)
                if [ -f "$dir/slow" ]; then
                  trap 'exit 130' TERM
                  echo '{"message_type":"status","percent_done":0.1,"total_files":10,"files_done":1,"total_bytes":1000,"bytes_done":100}'
                  for _ in $(seq 1 300); do sleep 0.1; done
                fi
                echo '{"message_type":"status","percent_done":0.5,"total_files":10,"files_done":5,"total_bytes":2048,"bytes_done":1024}'
                echo '{"message_type":"summary","files_new":4,"files_changed":1,"files_unmodified":5,"data_added":2048,"data_added_packed":1024,"total_files_processed":10,"total_bytes_processed":2048,"snapshot_id":"1a2b3c4d5e6f7a8b"}'
                if [ -f "$dir/unreadable" ]; then
                  echo '{"message_type":"error","error":{"message":"open /data/a.jpg: permission denied"},"during":"archival","item":"/data/a.jpg"}' >&2
                  exit 3
                fi ;;
              forget) echo '[{"tags":["smegshots"],"host":"","paths":null,"keep":[{"id":"new"}],"remove":[{"id":"old1"},{"id":"old2"}]}]' ;;
              snapshots) echo '[{"time":"2026-11-27T03:00:01.5+01:00","paths":["/data"],"tags":["smegshots"],"id":"1a2b3c4d5e6f7a8b","summary":{"total_files_processed":10,"total_bytes_processed":2048,"data_added_packed":1024}}]' ;;
              stats) echo '{"total_size":4096,"snapshots_count":1}' ;;
              check)
                if [ -f "$dir/damaged" ]; then
                  echo "Fatal: repository contains errors" >&2
                  exit 1
                fi
                echo "no errors were found" ;;
              *) echo "unexpected command: $command" >&2; exit 1 ;;
            esac
            """;

    private static final String PG_DUMP = """
            #!/usr/bin/env bash
            # Stand-in for pg_dump: writes a file where the real one would.
            dir="$(cd "$(dirname "$0")" && pwd)"
            printf 'pg_dump %s password=%s\\n' "$*" "$PGPASSWORD" >> "$dir/calls.log"
            while [ "$#" -gt 0 ]; do
              if [ "$1" = "--file" ]; then echo "dump" > "$2"; fi
              shift
            done
            """;

    static {
        try {
            TOOLS = Files.createTempDirectory("smegshots-backup-tools-");
            CALLS = TOOLS.resolve("calls.log");
            ENVIRONMENT = TOOLS.resolve("environment.log");
            INITIALIZED = TOOLS.resolve("initialized");
            for (final String[] tool : new String[][] {{"restic", RESTIC}, {"pg_dump", PG_DUMP}}) {
                final Path file = TOOLS.resolve(tool[0]);
                Files.writeString(file, tool[1]);
                Files.setPosixFilePermissions(file, PosixFilePermissions.fromString("rwx------"));
            }
        } catch (final IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    @DynamicPropertySource
    static void tools(final DynamicPropertyRegistry registry) {
        registry.add("smegshots.backup.restic-path", () -> TOOLS.resolve("restic").toString());
        registry.add("smegshots.backup.pg-dump-path", () -> TOOLS.resolve("pg_dump").toString());
    }

    private String admin;

    @BeforeEach
    void reset() throws Exception {
        admin = loginAsAdmin();
        waitUntilIdle();
        for (final String file : List.of("calls.log", "environment.log", "initialized", "slow", "unreadable", "damaged")) {
            Files.deleteIfExists(TOOLS.resolve(file));
        }
    }

    @Test
    void onlyAdminsReachTheBackup() throws Exception {
        final String username = "b" + java.util.UUID.randomUUID().toString().substring(0, 8);
        mockMvc.perform(post("/api/v1/admin/users").header(HttpHeaders.AUTHORIZATION, "Bearer " + admin)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"username":"%s","password":"password-123","displayName":"B","admin":false}""".formatted(username)))
                .andExpect(status().isCreated());
        final String user = login(username, "password-123");

        mockMvc.perform(get("/api/v1/admin/backup").header(HttpHeaders.AUTHORIZATION, "Bearer " + user)).andExpect(status().isForbidden());
        mockMvc.perform(post("/api/v1/admin/backup/run").header(HttpHeaders.AUTHORIZATION, "Bearer " + user)).andExpect(status().isForbidden());
    }

    @Test
    void savedSecretsAreNeverSentBackAndSurviveASaveWithoutThem() throws Exception {
        save(s3Settings("\"secretKey\":\"s3-secret\",", "\"password\":\"repo-password\","))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.passwordSet").value(true))
                .andExpect(jsonPath("$.secretKeySet").value(true))
                .andExpect(jsonPath("$.settings.destination.accessKey").value("KEYID"))
                .andExpect(jsonPath("$.settings.destination.path").value("photos"))
                .andExpect(jsonPath("$.settings.contents.database").value(true))
                .andExpect(jsonPath("$.status.resticVersion").value("0.18.1"))
                .andExpect(content().string(org.hamcrest.Matchers.not(containsString("s3-secret"))))
                .andExpect(content().string(org.hamcrest.Matchers.not(containsString("repo-password"))));

        save(s3Settings("", "")).andExpect(status().isOk());
        mockMvc.perform(post("/api/v1/admin/backup/test").header(HttpHeaders.AUTHORIZATION, "Bearer " + admin))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.ok").value(true))
                .andExpect(jsonPath("$.repositoryExists").value(false));

        assertThat(Files.readString(ENVIRONMENT))
                .contains("cat repository=s3:https://s3.example/bucket/photos password=repo-password")
                .contains("key=s3-secret");
        assertThat(Files.readString(CALLS)).doesNotContain("repo-password").doesNotContain("s3-secret");
    }

    @Test
    void rejectsIncompleteSettings() throws Exception {
        save("""
                {"destination":{"type":"SFTP","host":"u1.your-storagebox.de","user":"u1"},"password":"pw"}""")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("The path is missing"));
    }

    @Test
    void aBackupCreatesTheRepositoryDumpsTheDatabaseUploadsAndAppliesTheKeepRules() throws Exception {
        save(localSettings("repo-password", true, "\"retention\":{\"keepDaily\":7,\"keepWeekly\":4,\"prune\":true},")).andExpect(status().isOk());

        mockMvc.perform(post("/api/v1/admin/backup/run").header(HttpHeaders.AUTHORIZATION, "Bearer " + admin)).andExpect(status().isAccepted());
        waitUntilIdle();

        final String root = storageRoot().toString();
        final List<String> calls = Files.readAllLines(CALLS).stream().filter(call -> !call.equals("version")).toList();
        assertThat(calls).hasSize(8);
        assertThat(calls.get(0)).isEqualTo("cat config --no-lock");
        assertThat(calls.get(1)).isEqualTo("init");
        assertThat(calls.get(2)).isEqualTo("unlock");
        assertThat(calls.get(3)).startsWith("pg_dump --format=custom --compress=0 --no-password --host ")
                .contains("--file " + root + "/backup/database/smegshots.dump.part");
        assertThat(calls.get(4)).isEqualTo("backup --json --host smegshots --tag smegshots"
                + " --exclude " + root + "/tmp --exclude " + root + "/backup/cache --exclude " + root + "/backup/ssh"
                + " --exclude " + root + "/derivatives --exclude *.bak -- " + root);
        assertThat(calls.get(5)).isEqualTo("forget --json --tag smegshots --group-by  --keep-daily 7 --keep-weekly 4 --prune");
        assertThat(calls.get(6)).isEqualTo("stats --json --no-lock --mode raw-data");
        assertThat(calls.get(7)).isEqualTo("snapshots --json --no-lock --tag smegshots");
        assertThat(storageRoot().resolve("backup/database/smegshots.dump")).hasContent("dump\n");
        assertThat(INITIALIZED).exists();

        mockMvc.perform(get("/api/v1/admin/backup").header(HttpHeaders.AUTHORIZATION, "Bearer " + admin))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status.running").doesNotExist())
                .andExpect(jsonPath("$.status.lastBackupOk").value(true))
                .andExpect(jsonPath("$.status.lastBackupMessage")
                        .value("Snapshot 1a2b3c4d: 10 files, 2.0 KiB; 4 new, 1 changed, 1.0 KiB added. 2 old snapshots removed"))
                .andExpect(jsonPath("$.status.lastSuccessAt").exists())
                .andExpect(jsonPath("$.status.repositoryBytes").value(4096));
        mockMvc.perform(get("/api/v1/admin/backup/snapshots").header(HttpHeaders.AUTHORIZATION, "Bearer " + admin))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].id").value("1a2b3c4d5e6f7a8b"))
                .andExpect(jsonPath("$[0].time").value("2026-11-27T02:00:01.500Z"))
                .andExpect(jsonPath("$[0].bytes").value(2048));
        mockMvc.perform(get("/api/v1/admin/jobs").header(HttpHeaders.AUTHORIZATION, "Bearer " + admin))
                .andExpect(jsonPath("$[?(@.kind == 'BACKUP' && @.state == 'SUCCEEDED')].title").value(org.hamcrest.Matchers.hasItem("Back up to /mnt/backup/restic")))
                .andExpect(jsonPath("$[?(@.kind == 'BACKUP' && @.state == 'SUCCEEDED')].done").value(org.hamcrest.Matchers.hasItem(10)));
    }

    @Test
    void aBackupWithoutTheDatabaseRemovesAnOldDumpAndKeepsEverySnapshot() throws Exception {
        Files.createDirectories(storageRoot().resolve("backup/database"));
        Files.writeString(storageRoot().resolve("backup/database/smegshots.dump"), "old");
        Files.createFile(INITIALIZED);
        save(localSettings("repo-password", false, "")).andExpect(status().isOk());

        mockMvc.perform(post("/api/v1/admin/backup/run").header(HttpHeaders.AUTHORIZATION, "Bearer " + admin)).andExpect(status().isAccepted());
        waitUntilIdle();

        assertThat(storageRoot().resolve("backup/database/smegshots.dump")).doesNotExist();
        assertThat(Files.readString(CALLS)).doesNotContain("pg_dump").doesNotContain("init\n").doesNotContain("forget");
    }

    @Test
    void unreadableFilesAreReportedWithTheSnapshot() throws Exception {
        Files.createFile(TOOLS.resolve("unreadable"));
        save(localSettings("repo-password", false, "")).andExpect(status().isOk());

        mockMvc.perform(post("/api/v1/admin/backup/run").header(HttpHeaders.AUTHORIZATION, "Bearer " + admin)).andExpect(status().isAccepted());
        waitUntilIdle();

        mockMvc.perform(get("/api/v1/admin/backup").header(HttpHeaders.AUTHORIZATION, "Bearer " + admin))
                .andExpect(jsonPath("$.status.lastBackupOk").value(true))
                .andExpect(jsonPath("$.status.lastBackupMessage")
                        .value(containsString("Not everything could be read, e.g. open /data/a.jpg: permission denied")));
    }

    @Test
    void aWrongPasswordFailsTheBackupAndTheConnectionTest() throws Exception {
        Files.createFile(INITIALIZED);
        save(localSettings("wrong-password", false, "")).andExpect(status().isOk());

        mockMvc.perform(post("/api/v1/admin/backup/test").header(HttpHeaders.AUTHORIZATION, "Bearer " + admin))
                .andExpect(jsonPath("$.ok").value(false))
                .andExpect(jsonPath("$.repositoryExists").value(true));
        mockMvc.perform(post("/api/v1/admin/backup/run").header(HttpHeaders.AUTHORIZATION, "Bearer " + admin)).andExpect(status().isAccepted());
        waitUntilIdle();

        mockMvc.perform(get("/api/v1/admin/backup").header(HttpHeaders.AUTHORIZATION, "Bearer " + admin))
                .andExpect(jsonPath("$.status.lastBackupOk").value(false))
                .andExpect(jsonPath("$.status.lastBackupMessage").value("The encryption password does not open the repository"));
        mockMvc.perform(get("/api/v1/admin/jobs").header(HttpHeaders.AUTHORIZATION, "Bearer " + admin))
                .andExpect(jsonPath("$[?(@.kind == 'BACKUP' && @.state == 'FAILED')].message")
                        .value(org.hamcrest.Matchers.hasItem("The encryption password does not open the repository")));
        assertThat(Files.readString(CALLS)).doesNotContain("backup --json");
    }

    @Test
    void aRunningBackupShowsProgressRefusesASecondOneAndCanBeCancelled() throws Exception {
        Files.createFile(INITIALIZED);
        Files.createFile(TOOLS.resolve("slow"));
        save(localSettings("repo-password", false, "")).andExpect(status().isOk());

        mockMvc.perform(post("/api/v1/admin/backup/run").header(HttpHeaders.AUTHORIZATION, "Bearer " + admin)).andExpect(status().isAccepted());
        waitFor("$.status.running.percent");
        mockMvc.perform(get("/api/v1/admin/backup").header(HttpHeaders.AUTHORIZATION, "Bearer " + admin))
                .andExpect(jsonPath("$.status.running.kind").value("BACKUP"))
                .andExpect(jsonPath("$.status.running.phase").value("Uploading"))
                .andExpect(jsonPath("$.status.running.percent").value(0.1))
                .andExpect(jsonPath("$.status.running.totalBytes").value(1000));
        mockMvc.perform(post("/api/v1/admin/backup/run").header(HttpHeaders.AUTHORIZATION, "Bearer " + admin)).andExpect(status().isConflict());
        mockMvc.perform(post("/api/v1/admin/backup/check").header(HttpHeaders.AUTHORIZATION, "Bearer " + admin)).andExpect(status().isConflict());

        mockMvc.perform(post("/api/v1/admin/backup/cancel").header(HttpHeaders.AUTHORIZATION, "Bearer " + admin)).andExpect(status().isNoContent());
        waitUntilIdle();

        mockMvc.perform(get("/api/v1/admin/backup").header(HttpHeaders.AUTHORIZATION, "Bearer " + admin))
                .andExpect(jsonPath("$.status.lastBackupOk").value(false))
                .andExpect(jsonPath("$.status.lastBackupMessage").value(containsString("Cancelled")));
    }

    @Test
    void aCheckReportsWhatResticFinds() throws Exception {
        Files.createFile(INITIALIZED);
        save(localSettings("repo-password", false, "\"check\":{\"enabled\":false,\"day\":\"SUNDAY\",\"readDataPercent\":5},")).andExpect(status().isOk());

        mockMvc.perform(post("/api/v1/admin/backup/check").header(HttpHeaders.AUTHORIZATION, "Bearer " + admin)).andExpect(status().isAccepted());
        waitUntilIdle();
        mockMvc.perform(get("/api/v1/admin/backup").header(HttpHeaders.AUTHORIZATION, "Bearer " + admin))
                .andExpect(jsonPath("$.status.lastCheckOk").value(true))
                .andExpect(jsonPath("$.status.lastCheckMessage").value("No errors found; structure checked and 5 % of the data read back"));
        assertThat(Files.readString(CALLS)).contains("check --read-data-subset 5%");

        Files.createFile(TOOLS.resolve("damaged"));
        mockMvc.perform(post("/api/v1/admin/backup/check").header(HttpHeaders.AUTHORIZATION, "Bearer " + admin)).andExpect(status().isAccepted());
        waitUntilIdle();
        mockMvc.perform(get("/api/v1/admin/backup").header(HttpHeaders.AUTHORIZATION, "Bearer " + admin))
                .andExpect(jsonPath("$.status.lastCheckOk").value(false))
                .andExpect(jsonPath("$.status.lastCheckMessage").value("The check found problems: Fatal: repository contains errors"));
    }

    @Test
    void theScheduleListsTheNextRunAndSwitchingItOffRemovesIt() throws Exception {
        save(localSettings("repo-password", false, "\"schedule\":{\"enabled\":true,\"time\":\"03:00\",\"days\":[]},"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status.nextRunAt").exists());
        mockMvc.perform(get("/api/v1/admin/jobs").header(HttpHeaders.AUTHORIZATION, "Bearer " + admin))
                .andExpect(jsonPath("$[?(@.kind == 'BACKUP' && @.state == 'SCHEDULED')].length()").value(org.hamcrest.Matchers.hasSize(1)));

        save(localSettings("repo-password", false, "\"schedule\":{\"enabled\":false,\"time\":\"03:00\",\"days\":[]},"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status.nextRunAt").doesNotExist());
        mockMvc.perform(get("/api/v1/admin/jobs").header(HttpHeaders.AUTHORIZATION, "Bearer " + admin))
                .andExpect(jsonPath("$[?(@.kind == 'BACKUP' && @.state == 'SCHEDULED')]").isEmpty());
    }

    @Test
    void theServerMakesItsOwnSshKeyForSftpDestinations() throws Exception {
        final String body = mockMvc.perform(get("/api/v1/admin/backup/ssh-key").header(HttpHeaders.AUTHORIZATION, "Bearer " + admin))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        final String key = JsonPath.read(body, "$.publicKey");

        assertThat(key).startsWith("ssh-ed25519 ").endsWith(" smegshots-backup");
        assertThat(storageRoot().resolve("backup/ssh/id_ed25519")).exists();
        assertThat(Files.getPosixFilePermissions(storageRoot().resolve("backup/ssh/id_ed25519")))
                .isEqualTo(PosixFilePermissions.fromString("rw-------"));
        // Asking again gives the same key.
        mockMvc.perform(get("/api/v1/admin/backup/ssh-key").header(HttpHeaders.AUTHORIZATION, "Bearer " + admin))
                .andExpect(jsonPath("$.publicKey").value(key));

        save("""
                {"destination":{"type":"SFTP","host":"u1.your-storagebox.de","port":23,"user":"u1","path":"smegshots"},"password":"pw"}""")
                .andExpect(status().isOk());
        mockMvc.perform(post("/api/v1/admin/backup/test").header(HttpHeaders.AUTHORIZATION, "Bearer " + admin)).andExpect(status().isOk());
        assertThat(Files.readString(CALLS)).contains("-o sftp.args=-i '" + storageRoot() + "/backup/ssh/id_ed25519' -o IdentitiesOnly=yes");
        assertThat(Files.readString(ENVIRONMENT)).contains("repository=sftp://u1@u1.your-storagebox.de:23/smegshots");
    }

    private org.springframework.test.web.servlet.ResultActions save(final String json) throws Exception {
        return mockMvc.perform(put("/api/v1/admin/backup").header(HttpHeaders.AUTHORIZATION, "Bearer " + admin)
                .contentType(MediaType.APPLICATION_JSON).content(json));
    }

    private static String s3Settings(final String secretKey, final String password) {
        return """
                {"destination":{"type":"S3","endpoint":"s3.example","bucket":"bucket","path":"/photos/","accessKey":"KEYID",%s
                "environment":{},"options":[]},%s
                "contents":{"database":true,"derivatives":false,"libraryIds":[],"excludes":[]}}""".formatted(secretKey, password);
    }

    private static String localSettings(final String password, final boolean database, final String extra) {
        return """
                {"destination":{"type":"LOCAL","path":"/mnt/backup/restic"},"password":"%s",%s
                "contents":{"database":%s,"derivatives":false,"libraryIds":[],"excludes":["*.bak"]}}""".formatted(password, extra, database);
    }

    private void waitUntilIdle() throws Exception {
        for (int attempt = 0; attempt < 300; attempt++) {
            final String body = mockMvc.perform(get("/api/v1/admin/backup").header(HttpHeaders.AUTHORIZATION, "Bearer " + admin))
                    .andReturn().getResponse().getContentAsString();
            final List<Object> waiting = JsonPath.read(mockMvc.perform(get("/api/v1/admin/jobs").header(HttpHeaders.AUTHORIZATION, "Bearer " + admin))
                    .andReturn().getResponse().getContentAsString(),
                    "$[?(@.kind in ['BACKUP','BACKUP_CHECK'] && (@.state == 'RUNNING' || (@.state == 'SCHEDULED' && @.scheduledFor == null)))]");
            if (JsonPath.read(body, "$.status.running") == null && waiting.isEmpty()) {
                return;
            }
            Thread.sleep(100);
        }
        throw new AssertionError("The backup did not finish");
    }

    private void waitFor(final String path) throws Exception {
        for (int attempt = 0; attempt < 300; attempt++) {
            final String body = mockMvc.perform(get("/api/v1/admin/backup").header(HttpHeaders.AUTHORIZATION, "Bearer " + admin))
                    .andReturn().getResponse().getContentAsString();
            try {
                if (JsonPath.read(body, path) != null) {
                    return;
                }
            } catch (final com.jayway.jsonpath.PathNotFoundException e) {
                // Not there yet.
            }
            Thread.sleep(100);
        }
        throw new AssertionError("Never saw " + path);
    }
}
