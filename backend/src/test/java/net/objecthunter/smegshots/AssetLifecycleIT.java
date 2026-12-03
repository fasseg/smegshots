package net.objecthunter.smegshots;

import java.awt.Color;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.UUID;
import java.util.stream.Stream;

import com.jayway.jsonpath.JsonPath;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.hasSize;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class AssetLifecycleIT extends IntegrationTestBase {

    private String token;

    @BeforeEach
    void createUser() throws Exception {
        final String admin = loginAsAdmin();
        final String username = "user" + UUID.randomUUID().toString().substring(0, 8);
        mockMvc.perform(post("/api/v1/admin/users")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + admin)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"username":"%s","password":"password-123","displayName":"Test User","admin":false}"""
                                .formatted(username)))
                .andExpect(status().isCreated());
        token = login(username, "password-123");
    }

    @Test
    void uploadDedupeTrashRestoreAndPurge() throws Exception {
        final byte[] photo = TestImages.jpeg(640, 480, Color.ORANGE);
        final String checksum = TestImages.sha256(photo);

        final MvcResult created = upload(photo, checksum, "IMG_0001.jpg").andExpect(status().isCreated())
                .andExpect(jsonPath("$.status").value("ACTIVE"))
                .andExpect(jsonPath("$.mediaKind").value("PHOTO"))
                .andExpect(jsonPath("$.width").value(640))
                .andExpect(jsonPath("$.height").value(480))
                .andExpect(jsonPath("$.hasThumbnail").value(true))
                .andExpect(jsonPath("$.takenAt").value("2026-05-01T10:15:30Z"))
                .andExpect(jsonPath("$.takenAtLocal").value("2026-05-01T12:15:30"))
                .andReturn();
        final String id = JsonPath.read(created.getResponse().getContentAsString(), "$.id");

        upload(photo, checksum, "IMG_0001.jpg").andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(id));

        mockMvc.perform(post("/api/v1/assets/check").header(HttpHeaders.AUTHORIZATION, bearer())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"checksums":["%s","%s"]}""".formatted(checksum, "0".repeat(64))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.matches", hasSize(1)))
                .andExpect(jsonPath("$.matches[0].assetId").value(id))
                .andExpect(jsonPath("$.matches[0].status").value("ACTIVE"));

        mockMvc.perform(get("/api/v1/assets").header(HttpHeaders.AUTHORIZATION, bearer()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items", hasSize(1)))
                .andExpect(jsonPath("$.nextCursor").isEmpty());

        mockMvc.perform(get("/api/v1/assets/{id}/thumbnail", id).header(HttpHeaders.AUTHORIZATION, bearer()))
                .andExpect(status().isOk())
                .andExpect(header().string(HttpHeaders.CONTENT_TYPE, "image/jpeg"));
        mockMvc.perform(get("/api/v1/assets/{id}/original", id).header(HttpHeaders.AUTHORIZATION, bearer())
                        .header(HttpHeaders.RANGE, "bytes=0-9"))
                .andExpect(status().isPartialContent())
                .andExpect(header().string(HttpHeaders.CONTENT_LENGTH, "10"));
        final Path original = storedOriginal(id);
        assertThat(original).exists();

        mockMvc.perform(post("/api/v1/assets/trash").header(HttpHeaders.AUTHORIZATION, bearer())
                        .contentType(MediaType.APPLICATION_JSON).content(ids(id)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].status").value("TRASHED"));
        mockMvc.perform(get("/api/v1/assets").header(HttpHeaders.AUTHORIZATION, bearer()))
                .andExpect(jsonPath("$.items", hasSize(0)));
        mockMvc.perform(get("/api/v1/trash").header(HttpHeaders.AUTHORIZATION, bearer()))
                .andExpect(jsonPath("$.items", hasSize(1)));

        mockMvc.perform(post("/api/v1/assets/restore").header(HttpHeaders.AUTHORIZATION, bearer())
                        .contentType(MediaType.APPLICATION_JSON).content(ids(id)))
                .andExpect(jsonPath("$[0].status").value("ACTIVE"));
        mockMvc.perform(get("/api/v1/assets").header(HttpHeaders.AUTHORIZATION, bearer()))
                .andExpect(jsonPath("$.items", hasSize(1)));

        mockMvc.perform(post("/api/v1/assets/delete").header(HttpHeaders.AUTHORIZATION, bearer())
                        .contentType(MediaType.APPLICATION_JSON).content(ids(id)))
                .andExpect(status().isNoContent());
        assertThat(original).as("active assets are not purged").exists();

        mockMvc.perform(post("/api/v1/assets/trash").header(HttpHeaders.AUTHORIZATION, bearer())
                .contentType(MediaType.APPLICATION_JSON).content(ids(id)));
        mockMvc.perform(post("/api/v1/assets/delete").header(HttpHeaders.AUTHORIZATION, bearer())
                        .contentType(MediaType.APPLICATION_JSON).content(ids(id)))
                .andExpect(status().isNoContent());
        assertThat(original).doesNotExist();
        mockMvc.perform(get("/api/v1/assets/{id}", id).header(HttpHeaders.AUTHORIZATION, bearer()))
                .andExpect(status().isNotFound());

        upload(photo, checksum, "IMG_0001.jpg").andExpect(status().isGone())
                .andExpect(jsonPath("$.status").value("DELETED"));

        mockMvc.perform(get("/api/v1/sync/changes").header(HttpHeaders.AUTHORIZATION, bearer()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items", hasSize(1)))
                .andExpect(jsonPath("$.items[0].status").value("DELETED"))
                .andExpect(jsonPath("$.items[0].checksum").value(checksum));
    }

    @Test
    void syncChangesCursorStaysNonNullUntilAnEmptyPage() throws Exception {
        for (int i = 0; i < 3; i++) {
            final byte[] photo = TestImages.jpeg(40 + i, 32, Color.GREEN);
            upload(photo, TestImages.sha256(photo), "s" + i + ".jpg").andExpect(status().isCreated());
        }
        final String first = syncPage(null, 2, 2);
        assertThat(first).isNotNull();
        final String last = syncPage(first, 1, 2);
        assertThat(last).as("last non-empty page still has a cursor").isNotNull();
        assertThat(syncPage(last, 0, 2)).as("empty page ends the loop").isNull();

        final byte[] later = TestImages.jpeg(64, 32, Color.RED);
        final MvcResult created = upload(later, TestImages.sha256(later), "later.jpg")
                .andExpect(status().isCreated()).andReturn();
        final String id = JsonPath.read(created.getResponse().getContentAsString(), "$.id");
        mockMvc.perform(get("/api/v1/sync/changes").param("cursor", last).header(HttpHeaders.AUTHORIZATION, bearer()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items", hasSize(1)))
                .andExpect(jsonPath("$.items[0].id").value(id))
                .andExpect(jsonPath("$.nextCursor").isNotEmpty());
    }

    private String syncPage(final String cursor, final int expectedItems, final int limit) throws Exception {
        final MockHttpServletRequestBuilder request = get("/api/v1/sync/changes")
                .param("limit", String.valueOf(limit))
                .header(HttpHeaders.AUTHORIZATION, bearer());
        if (cursor != null) {
            request.param("cursor", cursor);
        }
        final MvcResult result = mockMvc.perform(request)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items", hasSize(expectedItems)))
                .andReturn();
        return JsonPath.read(result.getResponse().getContentAsString(), "$.nextCursor");
    }

    @Test
    void timelinePaginatesNewestFirstWithCursor() throws Exception {
        for (int i = 0; i < 3; i++) {
            final byte[] photo = TestImages.jpeg(32 + i, 32, Color.BLUE);
            upload(photo, TestImages.sha256(photo), "p" + i + ".jpg", Instant.parse("2026-01-0" + (i + 1) + "T00:00:00Z"))
                    .andExpect(status().isCreated());
        }
        final MvcResult first = mockMvc.perform(get("/api/v1/assets").param("limit", "2")
                        .header(HttpHeaders.AUTHORIZATION, bearer()))
                .andExpect(jsonPath("$.items", hasSize(2)))
                .andExpect(jsonPath("$.items[0].fileName").value("p2.jpg"))
                .andExpect(jsonPath("$.items[1].fileName").value("p1.jpg"))
                .andExpect(jsonPath("$.nextCursor").isNotEmpty())
                .andReturn();
        final String cursor = JsonPath.read(first.getResponse().getContentAsString(), "$.nextCursor");
        mockMvc.perform(get("/api/v1/assets").param("limit", "2").param("cursor", cursor)
                        .header(HttpHeaders.AUTHORIZATION, bearer()))
                .andExpect(jsonPath("$.items", hasSize(1)))
                .andExpect(jsonPath("$.items[0].fileName").value("p0.jpg"))
                .andExpect(jsonPath("$.nextCursor").isEmpty());
    }

    @Test
    void rejectsChecksumMismatchAndUnsupportedTypes() throws Exception {
        final byte[] photo = TestImages.jpeg(16, 16, Color.RED);
        upload(photo, "a".repeat(64), "x.jpg").andExpect(status().isBadRequest());
        mockMvc.perform(multipart("/api/v1/assets")
                        .file(new MockMultipartFile("file", "x.txt", "text/plain", TestImages.utf8("hello")))
                        .file(metadataPart(TestImages.sha256(TestImages.utf8("hello")), "x.txt", "text/plain", null))
                        .header(HttpHeaders.AUTHORIZATION, bearer()))
                .andExpect(status().isUnsupportedMediaType());
    }

    @Test
    void videoWithoutFfmpegIsStoredWithoutThumbnail() throws Exception {
        final byte[] fakeVideo = TestImages.utf8("not really a video but stored byte-exact");
        mockMvc.perform(multipart("/api/v1/assets")
                        .file(new MockMultipartFile("file", "clip.mp4", "video/mp4", fakeVideo))
                        .file(metadataPart(TestImages.sha256(fakeVideo), "clip.mp4", "video/mp4", Instant.parse("2026-02-02T02:02:02Z")))
                        .header(HttpHeaders.AUTHORIZATION, bearer()))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.mediaKind").value("VIDEO"))
                .andExpect(jsonPath("$.hasThumbnail").value(false));
    }

    @Test
    void rawUploadGetsUprightThumbnailFromEmbeddedPreview() throws Exception {
        final byte[] nef = TestRaw.nef(TestImages.jpeg(800, 600, Color.ORANGE), 6);
        final MvcResult created = mockMvc.perform(multipart("/api/v1/assets")
                        .file(new MockMultipartFile("file", "DSC_0001.NEF", "application/octet-stream", nef))
                        .file(metadataPart(TestImages.sha256(nef), "DSC_0001.NEF", "application/octet-stream", null))
                        .header(HttpHeaders.AUTHORIZATION, bearer()))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.mediaKind").value("PHOTO"))
                .andExpect(jsonPath("$.mimeType").value("image/x-nikon-nef"))
                .andExpect(jsonPath("$.hasThumbnail").value(true))
                .andExpect(jsonPath("$.width").value(600))
                .andExpect(jsonPath("$.height").value(800))
                .andReturn();
        final String id = JsonPath.read(created.getResponse().getContentAsString(), "$.id");
        final byte[] thumbnail = mockMvc.perform(get("/api/v1/assets/{id}/thumbnail", id).header(HttpHeaders.AUTHORIZATION, bearer()))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsByteArray();
        final java.awt.image.BufferedImage decoded = javax.imageio.ImageIO.read(new java.io.ByteArrayInputStream(thumbnail));
        assertThat(decoded.getHeight()).isGreaterThan(decoded.getWidth());
        mockMvc.perform(get("/api/v1/assets/{id}/original", id).header(HttpHeaders.AUTHORIZATION, bearer()))
                .andExpect(status().isOk())
                .andExpect(header().string(HttpHeaders.CONTENT_TYPE, "image/x-nikon-nef"));
    }

    @Test
    void tvImageIsScaledFromTheBestSourceIntoTheTvBox() throws Exception {
        assertThat(tvSize(uploadRaw(TestRaw.nef(TestImages.jpeg(3000, 2000, Color.CYAN), 1), "DSC_0100.NEF"))).isEqualTo(new int[] {1080, 720});
        assertThat(tvSize(uploadRaw(TestRaw.nef(TestImages.jpeg(3000, 2000, Color.PINK), 6), "DSC_0101.NEF"))).isEqualTo(new int[] {480, 720});

        final byte[] large = TestImages.jpeg(2400, 1600, Color.GRAY);
        final MvcResult jpeg = upload(large, TestImages.sha256(large), "large.jpg").andExpect(status().isCreated()).andReturn();
        assertThat(tvSize(JsonPath.read(jpeg.getResponse().getContentAsString(), "$.id"))).isEqualTo(new int[] {1080, 720});

        final byte[] small = TestImages.jpeg(64, 48, Color.GREEN);
        final MvcResult tiny = upload(small, TestImages.sha256(small), "small.jpg").andExpect(status().isCreated()).andReturn();
        assertThat(tvSize(JsonPath.read(tiny.getResponse().getContentAsString(), "$.id"))).as("never upscaled").isEqualTo(new int[] {64, 48});

        final byte[] video = TestImages.utf8("not a real video");
        final MvcResult clip = mockMvc.perform(multipart("/api/v1/assets")
                        .file(new MockMultipartFile("file", "clip.mp4", "video/mp4", video))
                        .file(metadataPart(TestImages.sha256(video), "clip.mp4", "video/mp4", null))
                        .header(HttpHeaders.AUTHORIZATION, bearer()))
                .andExpect(status().isCreated()).andReturn();
        mockMvc.perform(get("/api/v1/assets/{id}/tv", (String) JsonPath.read(clip.getResponse().getContentAsString(), "$.id"))
                        .header(HttpHeaders.AUTHORIZATION, bearer()))
                .andExpect(status().isNotFound());
    }

    private int[] tvSize(final String id) throws Exception {
        final byte[] body = mockMvc.perform(get("/api/v1/assets/{id}/tv", id).header(HttpHeaders.AUTHORIZATION, bearer()))
                .andExpect(status().isOk())
                .andExpect(header().string(HttpHeaders.CONTENT_TYPE, "image/jpeg"))
                .andReturn().getResponse().getContentAsByteArray();
        final java.awt.image.BufferedImage decoded = javax.imageio.ImageIO.read(new java.io.ByteArrayInputStream(body));
        return new int[] {decoded.getWidth(), decoded.getHeight()};
    }

    private String uploadRaw(final byte[] raw, final String name) throws Exception {
        final MvcResult created = mockMvc.perform(multipart("/api/v1/assets")
                        .file(new MockMultipartFile("file", name, "application/octet-stream", raw))
                        .file(metadataPart(TestImages.sha256(raw), name, "application/octet-stream", null))
                        .header(HttpHeaders.AUTHORIZATION, bearer()))
                .andExpect(status().isCreated()).andReturn();
        return JsonPath.read(created.getResponse().getContentAsString(), "$.id");
    }

    @Test
    void otherUsersCannotSeeMyAssets() throws Exception {
        final byte[] photo = TestImages.jpeg(20, 20, Color.GREEN);
        final MvcResult created = upload(photo, TestImages.sha256(photo), "mine.jpg").andExpect(status().isCreated()).andReturn();
        final String id = JsonPath.read(created.getResponse().getContentAsString(), "$.id");
        final String admin = loginAsAdmin();
        mockMvc.perform(get("/api/v1/assets/{id}", id).header(HttpHeaders.AUTHORIZATION, "Bearer " + admin))
                .andExpect(status().isNotFound());
        mockMvc.perform(get("/api/v1/assets/{id}", id)).andExpect(status().isUnauthorized());
    }

    private org.springframework.test.web.servlet.ResultActions upload(final byte[] bytes, final String checksum, final String name) throws Exception {
        return upload(bytes, checksum, name, Instant.parse("2026-05-01T10:15:30Z"));
    }

    private org.springframework.test.web.servlet.ResultActions upload(
            final byte[] bytes, final String checksum, final String name, final Instant takenAt) throws Exception {
        return mockMvc.perform(multipart("/api/v1/assets")
                .file(new MockMultipartFile("file", name, "image/jpeg", bytes))
                .file(metadataPart(checksum, name, "image/jpeg", takenAt))
                .header(HttpHeaders.AUTHORIZATION, bearer()));
    }

    private static MockMultipartFile metadataPart(final String checksum, final String name, final String mime, final Instant takenAt) {
        final String takenAtJson = takenAt == null ? "null" : "\"" + takenAt + "\"";
        final String json = """
                {"checksum":"%s","fileName":"%s","mimeType":"%s","takenAt":%s,"timeZone":"Europe/Berlin","deviceId":"dev1","deviceAssetId":"42"}"""
                .formatted(checksum, name, mime, takenAtJson);
        return new MockMultipartFile("metadata", "", MediaType.APPLICATION_JSON_VALUE, TestImages.utf8(json));
    }

    private static String ids(final String id) {
        return """
                {"ids":["%s"]}""".formatted(id);
    }

    private String bearer() {
        return "Bearer " + token;
    }

    private static Path storedOriginal(final String id) throws Exception {
        try (final Stream<Path> files = Files.walk(storageRoot().resolve("originals"))) {
            return files.filter(p -> p.getFileName().toString().startsWith(id)).findFirst().orElseThrow();
        }
    }
}
