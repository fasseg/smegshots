package net.objecthunter.smegshots;

import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

import com.jayway.jsonpath.JsonPath;
import net.objecthunter.smegshots.library.LibraryService;
import net.objecthunter.smegshots.maintenance.MaintenanceTasks;
import net.objecthunter.smegshots.maintenance.VideoLocationBackfill;
import net.objecthunter.smegshots.media.VideoInfo;
import net.objecthunter.smegshots.media.VideoProbe;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MvcResult;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.hasSize;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** ffprobe is replaced: what it prints for real files is covered by VideoProbeFilesTest. */
class VideoLocationBackfillIT extends IntegrationTestBase {

    private static final String TASK = "read-video-locations-v1";
    private static final Instant OLD_UPDATE = Instant.parse("2025-12-25T00:00:00Z");

    @MockitoBean
    private VideoProbe videoProbe;

    @Autowired
    private VideoLocationBackfill backfill;

    @Autowired
    private MaintenanceTasks maintenanceTasks;

    @Autowired
    private LibraryService libraryService;

    @Autowired
    private JdbcTemplate jdbc;

    @Test
    void fillsInVideosIndexedBeforeAndFeedsSync() throws Exception {
        final String admin = loginAsAdmin();
        final String username = "vl" + UUID.randomUUID().toString().substring(0, 8);
        final String userId = createUser(admin, username);
        final String user = login(username, "password-123");

        // Indexed while the position was not read: the probe knows nothing yet.
        when(videoProbe.probe(any())).thenReturn(Optional.empty());
        final String uploaded = uploadVideo(user, "phone.mp4");
        final String plain = uploadVideo(user, "camera.mp4");
        final Path dir = Files.createTempDirectory("smegshots-video-locations-");
        Files.write(dir.resolve("holiday.mp4"), TestImages.utf8("fake library video " + UUID.randomUUID()));
        final MvcResult created = mockMvc.perform(post("/api/v1/admin/libraries").header(HttpHeaders.AUTHORIZATION, "Bearer " + admin)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"ownerId\":\"%s\",\"name\":\"videos\",\"path\":\"%s\"}".formatted(userId, dir)))
                .andExpect(status().isCreated()).andReturn();
        final UUID libraryId = UUID.fromString(JsonPath.read(created.getResponse().getContentAsString(), "$.id"));
        awaitIdle(libraryId);
        libraryService.scanNow(libraryId);
        final String inLibrary = jdbc.queryForObject("select id from assets where library_id = ?", UUID.class, libraryId).toString();
        mockMvc.perform(get("/api/v1/assets/map").param("cellLon", "1").param("cellLat", "1")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + user))
                .andExpect(jsonPath("$", hasSize(0)));

        // Without a working ffprobe the task must stay pending instead of giving up on every video.
        maintenanceTasks.reset(TASK);
        assertThat(backfill.runIfPending()).isFalse();
        assertThat(maintenanceTasks.isDone(TASK)).isFalse();

        final String plainPath = jdbc.queryForObject("select original_path from assets where id = ?", String.class, UUID.fromString(plain));
        when(videoProbe.probe(any())).thenAnswer(call -> {
            final Path file = call.getArgument(0);
            return Optional.of(file.toString().endsWith(plainPath)
                    ? VideoInfo.UNKNOWN
                    : new VideoInfo(160, 120, 1000L, null, 48.1372, 11.5756));
        });
        jdbc.update("update assets set updated_at = ? where owner_id = ?", Timestamp.from(OLD_UPDATE), UUID.fromString(userId));

        assertThat(backfill.runIfPending()).isTrue();
        assertThat(maintenanceTasks.isDone(TASK)).isTrue();
        for (final String id : new String[] {uploaded, inLibrary}) {
            mockMvc.perform(get("/api/v1/assets/{id}", id).header(HttpHeaders.AUTHORIZATION, "Bearer " + user))
                    .andExpect(jsonPath("$.latitude").value(48.1372))
                    .andExpect(jsonPath("$.longitude").value(11.5756));
            assertThat(updatedAt(id)).isAfter(OLD_UPDATE);
        }
        mockMvc.perform(get("/api/v1/assets/{id}", plain).header(HttpHeaders.AUTHORIZATION, "Bearer " + user))
                .andExpect(jsonPath("$.latitude").isEmpty());
        assertThat(updatedAt(plain)).isEqualTo(OLD_UPDATE);

        final String cursor = new net.objecthunter.smegshots.common.Cursor(OLD_UPDATE, UUID.fromString("ffffffff-ffff-ffff-ffff-ffffffffffff")).encode();
        mockMvc.perform(get("/api/v1/sync/changes").param("cursor", cursor).header(HttpHeaders.AUTHORIZATION, "Bearer " + user))
                .andExpect(jsonPath("$.items", hasSize(2)))
                .andExpect(jsonPath("$.items[?(@.id == '" + uploaded + "')].latitude").value(contains(48.1372)));
        mockMvc.perform(get("/api/v1/assets/map").param("cellLon", "1").param("cellLat", "1")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + user))
                .andExpect(jsonPath("$", hasSize(1)))
                .andExpect(jsonPath("$[0].count").value(2));

        assertThat(backfill.runIfPending()).isFalse();
    }

    private Instant updatedAt(final String id) {
        return jdbc.queryForObject("select updated_at from assets where id = ?", Timestamp.class, UUID.fromString(id)).toInstant();
    }

    private void awaitIdle(final UUID libraryId) throws InterruptedException {
        for (int i = 0; i < 100; i++) {
            final boolean scanning = libraryService.list().stream().anyMatch(l -> l.id().equals(libraryId) && l.scanning());
            if (!scanning) {
                return;
            }
            Thread.sleep(100);
        }
    }

    private String createUser(final String admin, final String username) throws Exception {
        final MvcResult result = mockMvc.perform(post("/api/v1/admin/users").header(HttpHeaders.AUTHORIZATION, "Bearer " + admin)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"username\":\"" + username + "\",\"password\":\"password-123\",\"displayName\":\"V\",\"admin\":false}"))
                .andExpect(status().isCreated()).andReturn();
        return JsonPath.read(result.getResponse().getContentAsString(), "$.id");
    }

    private String uploadVideo(final String token, final String name) throws Exception {
        final byte[] bytes = TestImages.utf8("fake video " + name + " " + UUID.randomUUID());
        final String json = "{\"checksum\":\"" + TestImages.sha256(bytes) + "\",\"fileName\":\"" + name
                + "\",\"mimeType\":\"video/mp4\",\"takenAt\":\"2026-05-01T11:00:00Z\",\"timeZone\":\"Europe/Berlin\"}";
        final MvcResult result = mockMvc.perform(multipart("/api/v1/assets")
                        .file(new MockMultipartFile("file", name, "video/mp4", bytes))
                        .file(new MockMultipartFile("metadata", "", MediaType.APPLICATION_JSON_VALUE, TestImages.utf8(json)))
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + token))
                .andExpect(status().isCreated())
                .andReturn();
        return JsonPath.read(result.getResponse().getContentAsString(), "$.id");
    }
}
