package net.objecthunter.smegshots;

import java.awt.Color;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.List;
import java.util.UUID;

import com.jayway.jsonpath.JsonPath;
import net.objecthunter.smegshots.library.LibraryService;
import net.objecthunter.smegshots.maintenance.CaptureDateBackfill;
import net.objecthunter.smegshots.maintenance.MaintenanceTasks;
import net.objecthunter.smegshots.media.StorageLayout;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.web.servlet.MvcResult;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class CaptureDateRereadIT extends IntegrationTestBase {

    private static final Instant STALE = Instant.parse("2025-12-24T18:00:00Z");
    private static final Instant OLD_UPDATE = Instant.parse("2025-12-25T00:00:00Z");

    @Autowired
    private LibraryService libraryService;

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private MaintenanceTasks maintenanceTasks;

    @Autowired
    private CaptureDateBackfill backfill;

    @Autowired
    private StorageLayout storage;

    @Test
    void libraryRereadFixesStaleDatesAndFeedsSync() throws Exception {
        final String admin = loginAsAdmin();
        final String username = "cd" + UUID.randomUUID().toString().substring(0, 8);
        final String userId = createUser(admin, username);
        final String user = login(username, "password-123");

        final Path dir = Files.createTempDirectory("smegshots-dates-");
        Files.write(dir.resolve("DSC_0001.jpg"), exifJpeg("2023:06:07 08:09:10", "+02:00", Color.RED));
        Files.write(dir.resolve("IMG_20190501_100000.jpg"), TestImages.jpeg(20, 20, Color.GREEN));
        Files.write(dir.resolve("export.png"), TestPng.png(20, 20, Color.BLUE, TestPng.time(LocalDateTime.of(2020, 2, 2, 10, 0))));
        final MvcResult created = mockMvc.perform(post("/api/v1/admin/libraries").header(HttpHeaders.AUTHORIZATION, "Bearer " + admin)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"ownerId\":\"%s\",\"name\":\"dates\",\"path\":\"%s\"}".formatted(userId, dir)))
                .andExpect(status().isCreated()).andReturn();
        final UUID libraryId = UUID.fromString(JsonPath.read(created.getResponse().getContentAsString(), "$.id"));
        awaitIdle(libraryId);
        libraryService.scanNow(libraryId);

        final String camera = assetId(user, "DSC_0001.jpg");
        final String named = assetId(user, "IMG_20190501_100000.jpg");
        assertThat(field(user, camera, "$.takenAt")).isEqualTo("2023-06-07T06:09:10Z");
        assertThat(field(user, named, "$.takenAtLocal")).isEqualTo("2019-05-01T10:00:00");
        // Nothing says when the PNG was taken; its tIME chunk still beats the file time.
        final String exported = assetId(user, "export.png");
        assertThat(field(user, exported, "$.takenAt")).isEqualTo("2020-02-02T10:00:00Z");

        // As indexed before the fix: file time instead of the embedded dates.
        makeStale(camera);
        makeStale(exported);
        final String cursor = drainChanges(user, null);

        mockMvc.perform(post("/api/v1/admin/libraries/{id}/reread-dates", libraryId).header(HttpHeaders.AUTHORIZATION, "Bearer " + user))
                .andExpect(status().isForbidden());
        mockMvc.perform(post("/api/v1/admin/libraries/{id}/reread-dates", UUID.randomUUID()).header(HttpHeaders.AUTHORIZATION, "Bearer " + admin))
                .andExpect(status().isNotFound());
        mockMvc.perform(post("/api/v1/admin/libraries/{id}/reread-dates", libraryId).header(HttpHeaders.AUTHORIZATION, "Bearer " + admin))
                .andExpect(status().isAccepted());

        awaitTakenAt(user, camera, "2023-06-07T06:09:10Z");
        awaitTakenAt(user, exported, "2020-02-02T10:00:00Z");
        assertThat(field(user, camera, "$.takenAtLocal")).isEqualTo("2023-06-07T08:09:10");
        assertThat(Instant.parse(field(user, camera, "$.updatedAt"))).isAfter(OLD_UPDATE);
        final String changes = mockMvc.perform(get("/api/v1/sync/changes").param("cursor", cursor)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + user))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        assertThat(JsonPath.<List<String>>read(changes, "$.items[*].id")).containsExactlyInAnyOrder(camera, exported);

        // The admin's job list shows the re-read with its result; other users may not see it.
        mockMvc.perform(get("/api/v1/admin/jobs").header(HttpHeaders.AUTHORIZATION, "Bearer " + user))
                .andExpect(status().isForbidden());
        final String reread = "$[?(@.kind == 'LIBRARY_DATE_REREAD' && @.title == 'Re-read dates of library dates' && @.state == 'SUCCEEDED')]";
        String jobs = "[]";
        for (int i = 0; i < 100 && JsonPath.<List<Object>>read(jobs, reread).isEmpty(); i++) {
            Thread.sleep(100);
            jobs = mockMvc.perform(get("/api/v1/admin/jobs").header(HttpHeaders.AUTHORIZATION, "Bearer " + admin))
                    .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        }
        assertThat(JsonPath.<List<String>>read(jobs, reread + ".message")).containsExactly("3 checked, 2 updated, 0 failed");
        assertThat(JsonPath.<List<Integer>>read(jobs, reread + ".done")).containsExactly(3);
        assertThat(JsonPath.<List<Integer>>read(jobs, reread + ".total")).containsExactly(3);
        assertThat(JsonPath.<List<String>>read(jobs, "$[?(@.kind == 'LIBRARY_SCAN' && @.title == 'Scan library dates')].state"))
                .containsExactly("SUCCEEDED");
        assertThat(JsonPath.<List<Object>>read(jobs, "$[*]").size()).isLessThanOrEqualTo(100);
    }

    @Test
    void uploadRereadOnlyMovesAssetsWithEmbeddedDates() throws Exception {
        final String admin = loginAsAdmin();
        final String username = "cu" + UUID.randomUUID().toString().substring(0, 8);
        createUser(admin, username);
        final String user = login(username, "password-123");

        // The EXIF date wins over a far-off client hint at upload time.
        final byte[] withExif = exifJpeg("2022:03:04 05:06:07", "+01:00", Color.ORANGE);
        final String camera = upload(user, withExif, "camera.jpg", Instant.parse("2026-01-01T00:00:00Z"));
        assertThat(field(user, camera, "$.takenAt")).isEqualTo("2022-03-04T04:06:07Z");
        final Instant hint = Instant.parse("2024-04-04T04:04:04Z");
        final String plain = upload(user, TestImages.jpeg(30, 30, Color.PINK), "plain.jpg", hint);
        final String plainUpdated = field(user, plain, "$.updatedAt");

        // Without a client date (the web app sends none) a weaker embedded date beats the file time.
        final String metadataDate = "xmp:MetadataDate=\"2021-02-03T04:05:06+01:00\"";
        final String web = upload(user, TestPng.png(30, 30, Color.CYAN, TestPng.xmp(metadataDate)), "export.png", null);
        assertThat(field(user, web, "$.takenAt")).isEqualTo("2021-02-03T03:05:06Z");
        assertThat(field(user, web, "$.takenAtLocal")).isEqualTo("2021-02-03T04:05:06");
        // A client's date stands, even when it is far from that embedded date.
        final String phone = upload(user, TestPng.png(30, 30, Color.MAGENTA, TestPng.xmp(metadataDate)), "phone.png", hint);
        assertThat(field(user, phone, "$.takenAt")).isEqualTo(hint.toString());
        final String phoneUpdated = field(user, phone, "$.updatedAt");

        makeStale(camera);
        // As stored before the weaker dates were read: the file's own time.
        dateByFileTime(web);
        mockMvc.perform(post("/api/v1/admin/assets/reread-dates").header(HttpHeaders.AUTHORIZATION, "Bearer " + user))
                .andExpect(status().isForbidden());
        mockMvc.perform(post("/api/v1/admin/assets/reread-dates").header(HttpHeaders.AUTHORIZATION, "Bearer " + admin))
                .andExpect(status().isAccepted());
        awaitTakenAt(user, camera, "2022-03-04T04:06:07Z");
        assertThat(Instant.parse(field(user, camera, "$.updatedAt"))).isAfter(OLD_UPDATE);
        assertThat(field(user, plain, "$.takenAt")).isEqualTo(hint.toString());
        assertThat(field(user, plain, "$.updatedAt")).isEqualTo(plainUpdated);
        awaitTakenAt(user, web, "2021-02-03T03:05:06Z");
        assertThat(field(user, web, "$.takenAtLocal")).isEqualTo("2021-02-03T04:05:06");
        assertThat(field(user, phone, "$.takenAt")).isEqualTo(hint.toString());
        assertThat(field(user, phone, "$.updatedAt")).isEqualTo(phoneUpdated);

        // The one-time startup task does the same, once.
        makeStale(camera);
        maintenanceTasks.reset("reread-capture-dates-v2");
        assertThat(backfill.runIfPending()).isTrue();
        assertThat(field(user, camera, "$.takenAt")).isEqualTo("2022-03-04T04:06:07Z");
        assertThat(maintenanceTasks.isDone("reread-capture-dates-v2")).isTrue();
        assertThat(backfill.runIfPending()).isFalse();
    }

    private static byte[] exifJpeg(final String dateTimeOriginal, final String offset, final Color color) {
        final TestExif.Ifd ifd0 = new TestExif.Ifd()
                .children(TestExif.SUB_IFDS, new TestExif.Ifd().longValue(TestExif.NEW_SUBFILE_TYPE, 1))
                .children(TestExif.EXIF_IFD, new TestExif.Ifd()
                        .ascii(TestExif.DATE_TIME_ORIGINAL, dateTimeOriginal)
                        .ascii(TestExif.OFFSET_TIME_ORIGINAL, offset));
        return TestExif.jpegWithExif(TestImages.jpeg(32, 24, color), TestExif.tiff(ifd0));
    }

    private void makeStale(final String id) {
        jdbc.update("update assets set taken_at = ?, taken_at_local = ?, updated_at = ? where id = ?",
                Timestamp.from(STALE), LocalDateTime.of(2025, 12, 24, 19, 0), Timestamp.from(OLD_UPDATE), UUID.fromString(id));
    }

    /** Sets the stored date to the modification time of the stored original, as an upload without any date got it. */
    private void dateByFileTime(final String id) throws IOException {
        final UUID assetId = UUID.fromString(id);
        final String path = jdbc.queryForObject("select original_path from assets where id = ?", String.class, assetId);
        final Instant modified = Files.getLastModifiedTime(storage.resolve(path)).toInstant();
        jdbc.update("update assets set taken_at = ?, taken_at_local = ?, updated_at = ? where id = ?",
                Timestamp.from(modified), LocalDateTime.ofInstant(modified, ZoneId.of("Europe/Berlin")), Timestamp.from(OLD_UPDATE), assetId);
    }

    /** {@code takenAt} null uploads without a client date, like the web app. */
    private String upload(final String token, final byte[] bytes, final String name, final Instant takenAt) throws Exception {
        final String mimeType = name.endsWith(".png") ? "image/png" : "image/jpeg";
        final String date = takenAt == null ? "" : "\"takenAt\":\"" + takenAt + "\",";
        final String json = """
                {"checksum":"%s","fileName":"%s","mimeType":"%s",%s"timeZone":"Europe/Berlin"}"""
                .formatted(TestImages.sha256(bytes), name, mimeType, date);
        final MvcResult result = mockMvc.perform(multipart("/api/v1/assets")
                        .file(new MockMultipartFile("file", name, mimeType, bytes))
                        .file(new MockMultipartFile("metadata", "", MediaType.APPLICATION_JSON_VALUE, TestImages.utf8(json)))
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + token))
                .andExpect(status().isCreated()).andReturn();
        return JsonPath.read(result.getResponse().getContentAsString(), "$.id");
    }

    private String assetId(final String token, final String fileName) throws Exception {
        final String page = mockMvc.perform(get("/api/v1/assets").header(HttpHeaders.AUTHORIZATION, "Bearer " + token))
                .andReturn().getResponse().getContentAsString();
        return JsonPath.<List<String>>read(page, "$.items[?(@.fileName == '" + fileName + "')].id").getFirst();
    }

    private String field(final String token, final String id, final String path) throws Exception {
        final String body = mockMvc.perform(get("/api/v1/assets/{id}", id).header(HttpHeaders.AUTHORIZATION, "Bearer " + token))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        return String.valueOf((Object) JsonPath.read(body, path));
    }

    private void awaitTakenAt(final String token, final String id, final String expected) throws Exception {
        for (int i = 0; i < 100 && !expected.equals(field(token, id, "$.takenAt")); i++) {
            Thread.sleep(100);
        }
        assertThat(field(token, id, "$.takenAt")).isEqualTo(expected);
    }

    /** Pages through the change feed and returns the cursor after its last row. */
    private String drainChanges(final String token, final String start) throws Exception {
        String cursor = start;
        while (true) {
            final String body = mockMvc.perform(get("/api/v1/sync/changes").param("cursor", cursor)
                            .header(HttpHeaders.AUTHORIZATION, "Bearer " + token))
                    .andReturn().getResponse().getContentAsString();
            final String next = JsonPath.read(body, "$.nextCursor");
            if (next == null) {
                return cursor;
            }
            cursor = next;
        }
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
                        .content("{\"username\":\"" + username + "\",\"password\":\"password-123\",\"displayName\":\"Dates\",\"admin\":false}"))
                .andExpect(status().isCreated()).andReturn();
        return JsonPath.read(result.getResponse().getContentAsString(), "$.id");
    }
}
