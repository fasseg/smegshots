package net.objecthunter.smegshots.backup;

import java.time.Instant;
import java.util.List;

import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

import static org.assertj.core.api.Assertions.assertThat;

/** Lines as restic's scripting documentation gives them. */
class ResticOutputTest {

    private final JsonMapper json = JsonMapper.builder().build();

    @Test
    void readsProgressAndSummaryOfABackup() {
        final ResticOutput.Progress progress = ResticOutput.json(json, """
                {"message_type":"status","seconds_elapsed":12,"seconds_remaining":48,"percent_done":0.2,"total_files":500,\
                "files_done":100,"total_bytes":5000000,"bytes_done":1000000,"error_count":2,"current_files":["/a.jpg"]}""")
                .flatMap(ResticOutput::progress).orElseThrow();
        assertThat(progress).isEqualTo(new ResticOutput.Progress(0.2, 100, 500, 1_000_000, 5_000_000, 48L, 2));

        final ResticOutput.Summary summary = ResticOutput.json(json, """
                {"message_type":"summary","files_new":3,"files_changed":1,"files_unmodified":496,"data_added":4096,\
                "data_added_packed":2048,"total_files_processed":500,"total_bytes_processed":5000000,\
                "snapshot_id":"1a2b3c4d5e6f"}""").flatMap(ResticOutput::summary).orElseThrow();
        assertThat(summary).isEqualTo(new ResticOutput.Summary("1a2b3c4d5e6f", 3, 1, 500, 5_000_000, 2048));

        assertThat(ResticOutput.json(json, "open repository")).isEmpty();
        assertThat(ResticOutput.json(json, "{broken")).isEmpty();
    }

    @Test
    void explainsAFailureWithResticsOwnLastWords() {
        final ToolRunner.Result fatal = new ToolRunner.Result(10, List.of(), List.of(
                "{\"message_type\":\"exit_error\",\"code\":10,\"message\":\"Fatal: repository does not exist: unable to open config file\"}"));
        assertThat(ResticOutput.failure(json, fatal)).isEqualTo("Fatal: repository does not exist: unable to open config file");
        assertThat(ResticOutput.repositoryMissing(fatal)).isTrue();

        final ToolRunner.Result old = new ToolRunner.Result(1, List.of(), List.of(
                "Fatal: unable to open config file: Lstat: file does not exist", "Is there a repository at the following location?",
                "sftp://u@host:23/repo"));
        assertThat(ResticOutput.repositoryMissing(old)).isTrue();
        assertThat(ResticOutput.failure(json, old)).contains("unable to open config file");

        assertThat(ResticOutput.wrongPassword(new ToolRunner.Result(12, List.of(), List.of()))).isTrue();
        assertThat(ResticOutput.wrongPassword(new ToolRunner.Result(1, List.of(), List.of("Fatal: wrong password or no key found")))).isTrue();
        assertThat(ResticOutput.failure(json, new ToolRunner.Result(1, List.of(), List.of()))).isEqualTo("exit code 1");
    }

    @Test
    void namesTheFirstFileThatCouldNotBeRead() {
        final ToolRunner.Result partial = new ToolRunner.Result(3, List.of(), List.of(
                "{\"message_type\":\"error\",\"error\":{\"message\":\"open /data/a.jpg: permission denied\"},\"during\":\"archival\",\"item\":\"/data/a.jpg\"}",
                "{\"message_type\":\"error\",\"error\":{\"message\":\"lstat: gone\"},\"during\":\"scan\",\"item\":\"/data/b.jpg\"}"));

        assertThat(ResticOutput.firstItemError(json, partial)).isEqualTo("open /data/a.jpg: permission denied");
    }

    @Test
    void listsSnapshotsNewestFirst() {
        final List<SnapshotDto> snapshots = ResticOutput.snapshots(json, List.of("""
                [{"time":"2026-11-26T03:00:02.123456789+01:00","tree":"t","paths":["/data"],"hostname":"smegshots","id":"aaa",\
                "short_id":"aaa"},\
                {"time":"2026-11-27T03:00:01.5+01:00","paths":["/data","/srv/lib"],"tags":["smegshots"],"id":"bbb",\
                "summary":{"total_files_processed":10,"total_bytes_processed":2048,"data_added":512,"data_added_packed":256}}]"""));

        assertThat(snapshots).extracting(SnapshotDto::id).containsExactly("bbb", "aaa");
        assertThat(snapshots.getFirst()).isEqualTo(new SnapshotDto("bbb", Instant.parse("2026-11-27T02:00:01.5Z"),
                List.of("/data", "/srv/lib"), 10L, 2048L, 256L));
        assertThat(snapshots.getLast().files()).isNull();
    }

    @Test
    void countsForgottenSnapshotsAndReadsSizesAndVersions() {
        assertThat(ResticOutput.forgotten(json, List.of(
                "[{\"tags\":null,\"host\":\"\",\"paths\":null,\"keep\":[{\"id\":\"k\"}],\"remove\":[{\"id\":\"a\"},{\"id\":\"b\"}]}]",
                "{\"message_type\":\"summary\",\"blobs\":{}}"))).isEqualTo(2);
        assertThat(ResticOutput.totalSize(json, List.of("{\"total_size\":2199023255552,\"snapshots_count\":3}"))).contains(2199023255552L);
        assertThat(ResticOutput.version(List.of("restic 0.18.1 compiled with go1.24.4 on linux/amd64"))).contains("0.18.1");
        assertThat(ResticOutput.bytes(512)).isEqualTo("512 B");
        assertThat(ResticOutput.bytes(2199023255552L)).isEqualTo("2.0 TiB");
    }
}
