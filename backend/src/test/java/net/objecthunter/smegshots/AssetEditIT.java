package net.objecthunter.smegshots;

import java.awt.Color;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.UUID;

import javax.imageio.ImageIO;

import com.jayway.jsonpath.JsonPath;
import net.objecthunter.smegshots.edit.AssetEditRepository;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class AssetEditIT extends IntegrationTestBase {

    private static final String RECIPE = """
            {"version":1,"geometry":{"quarterTurns":1,"crop":{"cx":0.5,"cy":0.5,"w":1,"h":1}},"adjust":{"brightness":12},"markup":[]}""";

    private record Account(String id, String token) {
    }

    @Autowired
    private AssetEditRepository editRepository;

    @Test
    void saveReeditAndRevert() throws Exception {
        final Account owner = account("edo");
        final byte[] original = TestImages.jpeg(120, 80, Color.ORANGE);
        final String id = upload(owner, original, "IMG_0001.JPG", "image/jpeg");
        final String before = JsonPath.read(asset(owner, id), "$.updatedAt");
        mockMvc.perform(as(get("/api/v1/assets/{id}", id), owner))
                .andExpect(jsonPath("$.edited").value(false))
                .andExpect(jsonPath("$.editedAt").doesNotExist())
                .andExpect(jsonPath("$.contentVersion").value(0))
                .andExpect(jsonPath("$.editable").value(true))
                .andExpect(jsonPath("$.originalWidth").value(120));
        mockMvc.perform(as(get("/api/v1/assets/{id}/edit", id), owner)).andExpect(status().isNotFound());
        mockMvc.perform(as(get("/api/v1/assets/{id}/edit/image", id), owner)).andExpect(status().isNotFound());

        // Save: portrait crop of a landscape photo.
        final byte[] first = TestImages.jpeg(60, 90, Color.BLUE);
        final MvcResult saved = save(owner, id, RECIPE, jpegPart(first))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.edited").value(true))
                .andExpect(jsonPath("$.editedAt").isNotEmpty())
                .andExpect(jsonPath("$.contentVersion").value(1))
                .andExpect(jsonPath("$.width").value(60))
                .andExpect(jsonPath("$.height").value(90))
                .andExpect(jsonPath("$.originalWidth").value(120))
                .andExpect(jsonPath("$.originalHeight").value(80))
                .andExpect(jsonPath("$.sizeBytes").value(original.length))
                .andExpect(jsonPath("$.checksum").value(TestImages.sha256(original)))
                .andExpect(jsonPath("$.mimeType").value("image/jpeg"))
                .andExpect(jsonPath("$.editable").value(true))
                .andReturn();
        final String after = JsonPath.read(saved.getResponse().getContentAsString(), "$.updatedAt");
        assertThat(after).isNotEqualTo(before);
        mockMvc.perform(as(get("/api/v1/sync/changes"), owner))
                .andExpect(jsonPath("$.items[?(@.id == '" + id + "')].contentVersion").value(contains(1)))
                .andExpect(jsonPath("$.items[?(@.id == '" + id + "')].edited").value(contains(true)));
        assertThat(size(owner, "/api/v1/assets/{id}/preview", id)).satisfies(d -> assertThat(d[1]).isGreaterThan(d[0]));
        assertThat(size(owner, "/api/v1/assets/{id}/thumbnail", id)).satisfies(d -> assertThat(d[1]).isGreaterThan(d[0]));
        assertThat(size(owner, "/api/v1/assets/{id}/tv", id)).satisfies(d -> assertThat(d[1]).isGreaterThan(d[0]));
        final byte[] originalBytes = mockMvc.perform(as(get("/api/v1/assets/{id}/original", id), owner))
                .andReturn().getResponse().getContentAsByteArray();
        assertThat(TestImages.sha256(originalBytes)).isEqualTo(TestImages.sha256(original));
        mockMvc.perform(as(get("/api/v1/assets/{id}/edit", id), owner))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.assetId").value(id))
                .andExpect(jsonPath("$.contentVersion").value(1))
                .andExpect(jsonPath("$.editedAt").isNotEmpty())
                .andExpect(jsonPath("$.width").value(60))
                .andExpect(jsonPath("$.height").value(90))
                .andExpect(jsonPath("$.sizeBytes").value(first.length))
                .andExpect(content().string(containsString("\"recipe\":" + RECIPE.strip())));
        mockMvc.perform(as(get("/api/v1/assets/{id}/edit/image", id), owner))
                .andExpect(status().isOk())
                .andExpect(header().string(HttpHeaders.CONTENT_TYPE, "image/jpeg"))
                .andExpect(header().string(HttpHeaders.CONTENT_DISPOSITION, containsString("IMG_0001-edited.jpg")))
                .andExpect(content().bytes(first));
        mockMvc.perform(as(get("/api/v1/assets/{id}/edit/image", id), owner).header(HttpHeaders.RANGE, "bytes=0-9"))
                .andExpect(status().isPartialContent());
        final Path v1 = editFile(owner, id, 1);
        assertThat(v1).exists();

        // Re-edit: version 2, the first file is gone.
        final byte[] second = TestImages.jpeg(90, 50, Color.GREEN);
        save(owner, id, "{\"version\":1}", jpegPart(second))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.contentVersion").value(2))
                .andExpect(jsonPath("$.width").value(90));
        assertThat(v1).doesNotExist();
        assertThat(editFile(owner, id, 2)).exists();
        mockMvc.perform(as(get("/api/v1/assets/{id}/edit/image", id), owner)).andExpect(content().bytes(second));

        // Trash and restore keep the edit.
        mockMvc.perform(as(post("/api/v1/assets/trash"), owner).contentType(MediaType.APPLICATION_JSON).content(ids(id)))
                .andExpect(status().isOk());
        mockMvc.perform(as(post("/api/v1/assets/restore"), owner).contentType(MediaType.APPLICATION_JSON).content(ids(id)))
                .andExpect(jsonPath("$[0].edited").value(true));

        // Re-uploading the original finds the edited asset.
        mockMvc.perform(uploadRequest(owner, original, "again.jpg", "image/jpeg"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(id))
                .andExpect(jsonPath("$.edited").value(true));

        // Revert: version 3, previews back to the original, files gone; idempotent afterwards.
        mockMvc.perform(as(delete("/api/v1/assets/{id}/edit", id), owner))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.edited").value(false))
                .andExpect(jsonPath("$.editedAt").doesNotExist())
                .andExpect(jsonPath("$.contentVersion").value(3))
                .andExpect(jsonPath("$.width").value(120))
                .andExpect(jsonPath("$.height").value(80))
                .andExpect(jsonPath("$.hasThumbnail").value(true));
        assertThat(size(owner, "/api/v1/assets/{id}/preview", id)).satisfies(d -> assertThat(d[0]).isGreaterThan(d[1]));
        assertThat(size(owner, "/api/v1/assets/{id}/tv", id)).satisfies(d -> assertThat(d[0]).isGreaterThan(d[1]));
        assertThat(editFile(owner, id, 2)).doesNotExist();
        assertThat(editRepository.existsById(UUID.fromString(id))).isFalse();
        final String reverted = JsonPath.read(asset(owner, id), "$.updatedAt");
        mockMvc.perform(as(delete("/api/v1/assets/{id}/edit", id), owner))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.contentVersion").value(3))
                .andExpect(jsonPath("$.updatedAt").value(reverted));
        mockMvc.perform(as(get("/api/v1/assets/{id}/edit", id), owner)).andExpect(status().isNotFound());
        mockMvc.perform(as(get("/api/v1/assets/{id}/edit/image", id), owner)).andExpect(status().isNotFound());

        // A save after the revert continues counting.
        save(owner, id, RECIPE, jpegPart(first)).andExpect(jsonPath("$.contentVersion").value(4));
        assertThat(editFile(owner, id, 4)).exists();
    }

    @Test
    void rejectsWhatCannotBeEdited() throws Exception {
        final Account owner = account("edr");
        final String id = upload(owner, TestImages.jpeg(50, 40, Color.RED), "a.jpg", "image/jpeg");
        final byte[] video = TestImages.utf8("not a real video " + UUID.randomUUID());
        final String clip = upload(owner, video, "clip.mp4", "video/mp4");
        final MockMultipartFile image = jpegPart(TestImages.jpeg(40, 50, Color.WHITE));

        mockMvc.perform(as(get("/api/v1/assets/{id}", clip), owner)).andExpect(jsonPath("$.editable").value(false));
        save(owner, clip, RECIPE, image).andExpect(status().isBadRequest());
        mockMvc.perform(as(get("/api/v1/assets/{id}/edit/source", clip), owner)).andExpect(status().isBadRequest());

        for (final String bad : List.of("[]", "{}", "{\"version\":\"1\"}", "{\"version\":1.5}", "not json", "{\"version\":1")) {
            save(owner, id, bad, image).andExpect(status().isBadRequest());
        }
        save(owner, id, "{\"version\":1,\"pad\":\"" + "x".repeat(1024 * 1024) + "\"}", image).andExpect(status().isBadRequest());
        final ByteArrayOutputStream png = new ByteArrayOutputStream();
        ImageIO.write(new BufferedImage(8, 8, BufferedImage.TYPE_INT_RGB), "png", png);
        save(owner, id, RECIPE, new MockMultipartFile("image", "e.png", "image/png", png.toByteArray()))
                .andExpect(status().isUnsupportedMediaType());
        final byte[] truncated = new byte[] {(byte) 0xFF, (byte) 0xD8, (byte) 0xFF, (byte) 0xE0, 0, 0};
        save(owner, id, RECIPE, jpegPart(truncated)).andExpect(status().isBadRequest());
        mockMvc.perform(multipart(HttpMethod.PUT, "/api/v1/assets/{id}/edit", id)
                        .file(new MockMultipartFile("recipe", "", MediaType.APPLICATION_JSON_VALUE, TestImages.utf8(RECIPE)))
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + owner.token()))
                .andExpect(status().isBadRequest());
        save(owner, UUID.randomUUID().toString(), RECIPE, image).andExpect(status().isNotFound());
        mockMvc.perform(as(delete("/api/v1/assets/{id}/edit", UUID.randomUUID()), owner)).andExpect(status().isNotFound());

        mockMvc.perform(as(post("/api/v1/assets/trash"), owner).contentType(MediaType.APPLICATION_JSON).content(ids(id)))
                .andExpect(status().isOk());
        save(owner, id, RECIPE, image).andExpect(status().isConflict());
        mockMvc.perform(as(get("/api/v1/assets/{id}", id), owner))
                .andExpect(jsonPath("$.edited").value(false))
                .andExpect(jsonPath("$.contentVersion").value(0));
    }

    @Test
    void partnersStrangersAndLockedSessionsCannotEdit() throws Exception {
        final Account owner = account("edp");
        final Account partner = account("par");
        final Account stranger = account("str");
        final String id = upload(owner, TestImages.jpeg(64, 48, Color.CYAN), "shared.jpg", "image/jpeg");
        final byte[] edited = TestImages.jpeg(48, 64, Color.MAGENTA);
        save(owner, id, RECIPE, jpegPart(edited)).andExpect(status().isOk());
        mockMvc.perform(as(put("/api/v1/sharing/partners/{id}", partner.id()), owner)).andExpect(status().isCreated());

        mockMvc.perform(as(get("/api/v1/assets/{id}", id), partner))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.shared").value(true))
                .andExpect(jsonPath("$.edited").value(true))
                .andExpect(jsonPath("$.contentVersion").value(1))
                .andExpect(jsonPath("$.width").value(48))
                .andExpect(jsonPath("$.editable").value(false));
        mockMvc.perform(as(get("/api/v1/shared/{id}/assets", owner.id()), partner))
                .andExpect(jsonPath("$.items[0].editable").value(false));
        mockMvc.perform(as(get("/api/v1/assets/{id}/edit/image", id), partner))
                .andExpect(status().isOk())
                .andExpect(content().bytes(edited));
        mockMvc.perform(as(get("/api/v1/assets/{id}/preview", id), partner)).andExpect(status().isOk());
        for (final Account outsider : List.of(partner, stranger)) {
            mockMvc.perform(as(get("/api/v1/assets/{id}/edit", id), outsider)).andExpect(status().isNotFound());
            mockMvc.perform(as(get("/api/v1/assets/{id}/edit/source", id), outsider)).andExpect(status().isNotFound());
            save(outsider, id, RECIPE, jpegPart(TestImages.jpeg(10, 10, Color.BLACK))).andExpect(status().isNotFound());
            mockMvc.perform(as(delete("/api/v1/assets/{id}/edit", id), outsider)).andExpect(status().isNotFound());
        }
        mockMvc.perform(as(get("/api/v1/assets/{id}/edit/image", id), stranger)).andExpect(status().isNotFound());
        mockMvc.perform(as(get("/api/v1/assets/{id}/edit/image", id), owner)).andExpect(content().bytes(edited));

        // Hidden: every edit endpoint still works for the owner (no unlock), partners get 404.
        mockMvc.perform(as(post("/api/v1/assets/hide"), owner).contentType(MediaType.APPLICATION_JSON).content(ids(id)))
                .andExpect(status().isOk());
        final String username = JsonPath.read(mockMvc.perform(as(get("/api/v1/me"), owner)).andReturn().getResponse().getContentAsString(),
                "$.username");
        final Account otherSession = new Account(owner.id(), login(username, "password-123"));
        mockMvc.perform(as(get("/api/v1/assets/{id}/edit", id), otherSession)).andExpect(status().isOk());
        mockMvc.perform(as(get("/api/v1/assets/{id}/edit/image", id), otherSession)).andExpect(status().isOk());
        mockMvc.perform(as(get("/api/v1/assets/{id}/edit/source", id), otherSession)).andExpect(status().isOk());
        mockMvc.perform(as(get("/api/v1/assets/{id}/edit/image", id), partner)).andExpect(status().isNotFound());
        save(otherSession, id, RECIPE, jpegPart(TestImages.jpeg(10, 10, Color.BLACK))).andExpect(status().isOk());
        mockMvc.perform(as(delete("/api/v1/assets/{id}/edit", id), otherSession))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.edited").value(false))
                .andExpect(jsonPath("$.hidden").value(true));
    }

    @Test
    void derivativeUrlsAreImmutableWithVersionAndRevalidatedWithout() throws Exception {
        final Account owner = account("edc");
        final String id = upload(owner, TestImages.jpeg(70, 50, Color.YELLOW), "c.jpg", "image/jpeg");
        save(owner, id, RECIPE, jpegPart(TestImages.jpeg(50, 70, Color.PINK))).andExpect(status().isOk());
        for (final String path : List.of("preview", "thumbnail", "tv", "edit/image")) {
            final String url = "/api/v1/assets/{id}/" + path;
            mockMvc.perform(as(get(url, id), owner).param("v", "1"))
                    .andExpect(status().isOk())
                    .andExpect(header().string(HttpHeaders.CACHE_CONTROL, containsString("immutable")))
                    .andExpect(header().string(HttpHeaders.CACHE_CONTROL, containsString("max-age=31536000")));
            mockMvc.perform(as(get(url, id), owner))
                    .andExpect(status().isOk())
                    .andExpect(header().string(HttpHeaders.CACHE_CONTROL, containsString("no-cache")))
                    .andExpect(header().string(HttpHeaders.CACHE_CONTROL, not(containsString("immutable"))))
                    .andExpect(header().string(HttpHeaders.ETAG, "\"" + id + "-1\""));
            mockMvc.perform(as(get(url, id), owner).header(HttpHeaders.IF_NONE_MATCH, "\"" + id + "-1\""))
                    .andExpect(status().isNotModified());
            mockMvc.perform(as(get(url, id), owner).header(HttpHeaders.IF_NONE_MATCH, "\"" + id + "-0\""))
                    .andExpect(status().isOk());
        }
        mockMvc.perform(as(get("/api/v1/assets/{id}/original", id), owner))
                .andExpect(header().string(HttpHeaders.CACHE_CONTROL, containsString("immutable")));
        mockMvc.perform(as(get("/api/v1/assets/{id}/edit/source", id), owner))
                .andExpect(status().isOk())
                .andExpect(header().string(HttpHeaders.CACHE_CONTROL, containsString("immutable")));
    }

    @Test
    void purgeRemovesEditFiles() throws Exception {
        final Account owner = account("edx");
        final String id = upload(owner, TestImages.jpeg(30, 20, Color.GRAY), "p.jpg", "image/jpeg");
        save(owner, id, RECIPE, jpegPart(TestImages.jpeg(20, 30, Color.DARK_GRAY))).andExpect(status().isOk());
        final Path file = editFile(owner, id, 1);
        assertThat(file).exists();
        mockMvc.perform(get("/api/v1/me/stats").header(HttpHeaders.AUTHORIZATION, "Bearer " + owner.token()))
                .andExpect(jsonPath("$.uploadedBytes").value(org.hamcrest.Matchers.greaterThan((int) Files.size(file))));
        mockMvc.perform(as(post("/api/v1/assets/trash"), owner).contentType(MediaType.APPLICATION_JSON).content(ids(id)))
                .andExpect(status().isOk());
        mockMvc.perform(as(post("/api/v1/assets/delete"), owner).contentType(MediaType.APPLICATION_JSON).content(ids(id)))
                .andExpect(status().isNoContent());
        assertThat(file).doesNotExist();
        assertThat(editRepository.existsById(UUID.fromString(id))).isFalse();
        mockMvc.perform(as(get("/api/v1/sync/changes"), owner))
                .andExpect(jsonPath("$.items[?(@.id == '" + id + "')].status").value(contains("DELETED")))
                .andExpect(jsonPath("$.items[?(@.id == '" + id + "')].edited").value(contains(false)))
                .andExpect(jsonPath("$.items[?(@.id == '" + id + "')].editable").value(contains(false)));
    }

    @Test
    void rawFilesAreEditedFromTheirUprightEmbeddedJpeg() throws Exception {
        final Account owner = account("edw");
        final byte[] embedded = TestImages.jpeg(800, 600, Color.ORANGE);
        final String rotated = upload(owner, TestRaw.nef(embedded, 6), "DSC_0001.NEF", "image/x-nikon-nef");
        final String upright = upload(owner, TestRaw.nef(TestImages.jpeg(640, 480, Color.BLUE), 1), "DSC_0002.NEF", "image/x-nikon-nef");
        mockMvc.perform(as(get("/api/v1/assets/{id}", rotated), owner))
                .andExpect(jsonPath("$.hasThumbnail").value(true))
                .andExpect(jsonPath("$.editable").value(true));

        final MvcResult source = mockMvc.perform(as(get("/api/v1/assets/{id}/edit/source", rotated), owner))
                .andExpect(status().isOk())
                .andExpect(header().string(HttpHeaders.CONTENT_TYPE, "image/jpeg"))
                .andExpect(header().string(HttpHeaders.CACHE_CONTROL, containsString("immutable")))
                .andReturn();
        final BufferedImage decoded = ImageIO.read(new ByteArrayInputStream(source.getResponse().getContentAsByteArray()));
        assertThat(decoded.getWidth()).isEqualTo(600);
        assertThat(decoded.getHeight()).isEqualTo(800);
        assertThat(storageRoot().resolve("derivatives").resolve(owner.id()).resolve(rotated + "-editsrc.jpg")).exists();
        final byte[] asIs = TestImages.jpeg(640, 480, Color.BLUE);
        mockMvc.perform(as(get("/api/v1/assets/{id}/edit/source", upright), owner))
                .andExpect(status().isOk())
                .andExpect(content().bytes(asIs));

        // Saved as a JPEG rendition; the RAW original stays what it was.
        save(owner, rotated, RECIPE, jpegPart(TestImages.jpeg(300, 400, Color.RED)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.mimeType").value("image/x-nikon-nef"))
                .andExpect(jsonPath("$.width").value(300))
                .andExpect(jsonPath("$.height").value(400));
        mockMvc.perform(as(delete("/api/v1/assets/{id}/edit", rotated), owner))
                .andExpect(jsonPath("$.hasThumbnail").value(true))
                .andExpect(jsonPath("$.contentVersion").value(2));
        assertThat(size(owner, "/api/v1/assets/{id}/preview", rotated)).satisfies(d -> assertThat(d[1]).isGreaterThan(d[0]));

        // No embedded JPEG: nothing to edit from.
        final byte[] bare = TestRaw.nef(new byte[0], 1);
        final String empty = upload(owner, bare, "DSC_0003.NEF", "image/x-nikon-nef");
        mockMvc.perform(as(get("/api/v1/assets/{id}", empty), owner)).andExpect(jsonPath("$.editable").value(false));
        mockMvc.perform(as(get("/api/v1/assets/{id}/edit/source", empty), owner)).andExpect(status().isNotFound());
    }

    // ---------------------------------------------------------------- helpers

    private Account account(final String prefix) throws Exception {
        final String admin = loginAsAdmin();
        final String username = prefix + UUID.randomUUID().toString().substring(0, 8);
        final MvcResult result = mockMvc.perform(post("/api/v1/admin/users").header(HttpHeaders.AUTHORIZATION, "Bearer " + admin)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"username\":\"" + username + "\",\"password\":\"password-123\",\"displayName\":\"E\",\"admin\":false}"))
                .andExpect(status().isCreated()).andReturn();
        return new Account(JsonPath.read(result.getResponse().getContentAsString(), "$.id"), login(username, "password-123"));
    }

    private org.springframework.test.web.servlet.RequestBuilder uploadRequest(final Account account, final byte[] bytes, final String name, final String mime) {
        final String json = "{\"checksum\":\"" + TestImages.sha256(bytes) + "\",\"fileName\":\"" + name
                + "\",\"mimeType\":\"" + mime + "\",\"takenAt\":\"2026-06-01T10:00:00Z\"}";
        return multipart("/api/v1/assets")
                .file(new MockMultipartFile("file", name, mime, bytes))
                .file(new MockMultipartFile("metadata", "", MediaType.APPLICATION_JSON_VALUE, TestImages.utf8(json)))
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + account.token());
    }

    private String upload(final Account account, final byte[] bytes, final String name, final String mime) throws Exception {
        final MvcResult result = mockMvc.perform(uploadRequest(account, bytes, name, mime)).andExpect(status().isCreated()).andReturn();
        return JsonPath.read(result.getResponse().getContentAsString(), "$.id");
    }

    private ResultActions save(final Account account, final String id, final String recipe, final MockMultipartFile image) throws Exception {
        return mockMvc.perform(multipart(HttpMethod.PUT, "/api/v1/assets/{id}/edit", id)
                .file(new MockMultipartFile("recipe", "", MediaType.APPLICATION_JSON_VALUE, TestImages.utf8(recipe)))
                .file(image)
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + account.token()));
    }

    private static MockMultipartFile jpegPart(final byte[] bytes) {
        return new MockMultipartFile("image", "edit.jpg", "image/jpeg", bytes);
    }

    private String asset(final Account account, final String id) throws Exception {
        return mockMvc.perform(as(get("/api/v1/assets/{id}", id), account)).andReturn().getResponse().getContentAsString();
    }

    /** Width and height of a served JPEG. */
    private int[] size(final Account account, final String url, final String id) throws Exception {
        final byte[] bytes = mockMvc.perform(as(get(url, id), account)).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsByteArray();
        final BufferedImage image = ImageIO.read(new ByteArrayInputStream(bytes));
        return new int[] {image.getWidth(), image.getHeight()};
    }

    private static Path editFile(final Account account, final String id, final int version) {
        return storageRoot().resolve("edits").resolve(account.id()).resolve(id + "-v" + version + ".jpg");
    }

    private static MockHttpServletRequestBuilder as(final MockHttpServletRequestBuilder request, final Account account) {
        return request.header(HttpHeaders.AUTHORIZATION, "Bearer " + account.token());
    }

    private static String ids(final String... ids) {
        return "{\"ids\":[\"" + String.join("\",\"", ids) + "\"]}";
    }
}
