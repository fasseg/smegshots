package net.objecthunter.smegshots;

import java.awt.Color;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Arrays;
import java.util.UUID;

import com.jayway.jsonpath.JsonPath;
import net.objecthunter.smegshots.asset.UploadSessionService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.ResultActions;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class UploadSessionIT extends IntegrationTestBase {

    private static final String UPLOADS = "/api/v1/assets/uploads";

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private UploadSessionService uploadSessionService;

    private String token;

    @BeforeEach
    void createUser() throws Exception {
        token = newUser();
    }

    @Test
    void chunkedUploadCompletesIntoAnAsset() throws Exception {
        final byte[] photo = TestImages.jpeg(320, 240, Color.MAGENTA);
        final String checksum = TestImages.sha256(photo);
        final int half = photo.length / 2;

        final String id = sessionId(create(token, checksum, "IMG_9001.jpg", "image/jpeg", photo.length)
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.offset").value(0))
                .andExpect(jsonPath("$.size").value(photo.length))
                .andExpect(jsonPath("$.checksum").value(checksum))
                .andExpect(jsonPath("$.fileName").value("IMG_9001.jpg"))
                .andExpect(jsonPath("$.expiresAt").isNotEmpty()));

        chunk(token, id, 0, Arrays.copyOfRange(photo, 0, half)).andExpect(status().isOk())
                .andExpect(jsonPath("$.offset").value(half));
        chunk(token, id, half, Arrays.copyOfRange(photo, half, photo.length)).andExpect(status().isOk())
                .andExpect(jsonPath("$.offset").value(photo.length));

        mockMvc.perform(post(UPLOADS + "/{id}/complete", id).header(HttpHeaders.AUTHORIZATION, bearer(token)))
                .andExpect(status().isCreated())
                .andExpect(header().string("X-Upload-Complete", "true"))
                .andExpect(jsonPath("$.checksum").value(checksum))
                .andExpect(jsonPath("$.width").value(320))
                .andExpect(jsonPath("$.deviceId").value("dev1"));

        assertThat(part(id)).doesNotExist();
        mockMvc.perform(get(UPLOADS + "/{id}", id).header(HttpHeaders.AUTHORIZATION, bearer(token)))
                .andExpect(status().isNotFound());
        mockMvc.perform(post(UPLOADS + "/{id}/complete", id).header(HttpHeaders.AUTHORIZATION, bearer(token)))
                .andExpect(status().isNotFound());
        mockMvc.perform(post("/api/v1/assets/check").header(HttpHeaders.AUTHORIZATION, bearer(token))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"checksums":["%s"]}""".formatted(checksum)))
                .andExpect(jsonPath("$.matches[0].status").value("ACTIVE"));
    }

    @Test
    void createResumesExistingSessionWithItsOffset() throws Exception {
        final byte[] bytes = TestImages.utf8("pretend this is a very long video file");
        final String checksum = TestImages.sha256(bytes);
        final String id = sessionId(create(token, checksum, "clip.mp4", "video/mp4", bytes.length).andExpect(status().isCreated()));
        chunk(token, id, 0, Arrays.copyOfRange(bytes, 0, 10)).andExpect(status().isOk());

        create(token, checksum, "clip-renamed.mp4", "video/mp4", bytes.length)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(id))
                .andExpect(jsonPath("$.offset").value(10))
                .andExpect(jsonPath("$.fileName").value("clip-renamed.mp4"));
        mockMvc.perform(get(UPLOADS + "/{id}", id).header(HttpHeaders.AUTHORIZATION, bearer(token)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.offset").value(10));

        final String replaced = sessionId(create(token, checksum, "clip.mp4", "video/mp4", bytes.length + 1)
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.offset").value(0)));
        assertThat(replaced).isNotEqualTo(id);
        assertThat(part(id)).doesNotExist();
    }

    @Test
    void wrongOffsetConflictsAndOverflowIsRejected() throws Exception {
        final byte[] bytes = TestImages.utf8("0123456789abcdef");
        final String id = sessionId(create(token, TestImages.sha256(bytes), "v.mp4", "video/mp4", bytes.length)
                .andExpect(status().isCreated()));
        chunk(token, id, 0, Arrays.copyOfRange(bytes, 0, 4)).andExpect(status().isOk());

        chunk(token, id, 8, Arrays.copyOfRange(bytes, 8, 16)).andExpect(status().isConflict())
                .andExpect(jsonPath("$.id").value(id))
                .andExpect(jsonPath("$.offset").value(4));
        chunk(token, id, 4, TestImages.utf8("this is far more than the declared size")).andExpect(status().isBadRequest());
        mockMvc.perform(post(UPLOADS + "/{id}/complete", id).header(HttpHeaders.AUTHORIZATION, bearer(token)))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.offset").value(4));

        mockMvc.perform(delete(UPLOADS + "/{id}", id).header(HttpHeaders.AUTHORIZATION, bearer(token)))
                .andExpect(status().isNoContent());
        assertThat(part(id)).doesNotExist();
        mockMvc.perform(get(UPLOADS + "/{id}", id).header(HttpHeaders.AUTHORIZATION, bearer(token)))
                .andExpect(status().isNotFound());
    }

    @Test
    void checksumMismatchDiscardsTheSession() throws Exception {
        final byte[] bytes = TestImages.utf8("actual content");
        final String id = sessionId(create(token, TestImages.sha256(TestImages.utf8("claimed content")), "v.mp4", "video/mp4", bytes.length)
                .andExpect(status().isCreated()));
        chunk(token, id, 0, bytes).andExpect(status().isOk());

        mockMvc.perform(post(UPLOADS + "/{id}/complete", id).header(HttpHeaders.AUTHORIZATION, bearer(token)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value(org.hamcrest.Matchers.startsWith("Checksum mismatch")));
        assertThat(part(id)).doesNotExist();
        mockMvc.perform(get(UPLOADS + "/{id}", id).header(HttpHeaders.AUTHORIZATION, bearer(token)))
                .andExpect(status().isNotFound());
    }

    @Test
    void createAnswersWithTheAssetWhenContentIsAlreadyStored() throws Exception {
        final byte[] photo = TestImages.jpeg(48, 48, Color.YELLOW);
        final String checksum = TestImages.sha256(photo);
        final MvcResult uploaded = mockMvc.perform(multipart("/api/v1/assets")
                        .file(new MockMultipartFile("file", "a.jpg", "image/jpeg", photo))
                        .file(new MockMultipartFile("metadata", "", MediaType.APPLICATION_JSON_VALUE, TestImages.utf8("""
                                {"checksum":"%s","fileName":"a.jpg","mimeType":"image/jpeg"}""".formatted(checksum))))
                        .header(HttpHeaders.AUTHORIZATION, bearer(token)))
                .andExpect(status().isCreated())
                .andReturn();
        final String assetId = JsonPath.read(uploaded.getResponse().getContentAsString(), "$.id");

        create(token, checksum.toUpperCase(java.util.Locale.ROOT), "a.jpg", "image/jpeg", photo.length)
                .andExpect(status().isOk())
                .andExpect(header().string("X-Upload-Complete", "true"))
                .andExpect(jsonPath("$.id").value(assetId))
                .andExpect(jsonPath("$.status").value("ACTIVE"));
    }

    @Test
    void rejectsUnsupportedTypesAndOversizedFiles() throws Exception {
        create(token, "b".repeat(64), "notes.txt", "text/plain", 10).andExpect(status().isUnsupportedMediaType());
        create(token, "b".repeat(64), "x.jpg", "image/jpeg", -1).andExpect(status().isBadRequest());
        create(token, "b".repeat(64), "x.jpg", "image/jpeg", Long.MAX_VALUE / 2).andExpect(status().isInsufficientStorage());
    }

    @Test
    void otherUsersCannotSeeOrTouchMySession() throws Exception {
        final byte[] bytes = TestImages.utf8("private bytes");
        final String id = sessionId(create(token, TestImages.sha256(bytes), "v.mp4", "video/mp4", bytes.length)
                .andExpect(status().isCreated()));
        final String other = newUser();

        mockMvc.perform(get(UPLOADS + "/{id}", id).header(HttpHeaders.AUTHORIZATION, bearer(other)))
                .andExpect(status().isNotFound());
        chunk(other, id, 0, bytes).andExpect(status().isNotFound());
        mockMvc.perform(post(UPLOADS + "/{id}/complete", id).header(HttpHeaders.AUTHORIZATION, bearer(other)))
                .andExpect(status().isNotFound());
        mockMvc.perform(delete(UPLOADS + "/{id}", id).header(HttpHeaders.AUTHORIZATION, bearer(other)))
                .andExpect(status().isNotFound());
        mockMvc.perform(get(UPLOADS + "/{id}", id)).andExpect(status().isUnauthorized());

        mockMvc.perform(get(UPLOADS + "/{id}", id).header(HttpHeaders.AUTHORIZATION, bearer(token)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.offset").value(0));
    }

    @Test
    void purgeRemovesExpiredSessionsAndOrphanedParts() throws Exception {
        final byte[] bytes = TestImages.utf8("abandoned upload");
        final String id = sessionId(create(token, TestImages.sha256(bytes), "v.mp4", "video/mp4", bytes.length)
                .andExpect(status().isCreated()));
        chunk(token, id, 0, Arrays.copyOfRange(bytes, 0, 5)).andExpect(status().isOk());
        jdbc.update("update upload_sessions set updated_at = now() - interval '8 days' where id = ?", UUID.fromString(id));

        final Path orphan = storageRoot().resolve("tmp/uploads").resolve(UUID.randomUUID() + ".part");
        Files.writeString(orphan, "left behind");
        Files.setLastModifiedTime(orphan, FileTime.from(Instant.now().minus(2, ChronoUnit.HOURS)));

        mockMvc.perform(get(UPLOADS + "/{id}", id).header(HttpHeaders.AUTHORIZATION, bearer(token)))
                .andExpect(status().isNotFound());
        assertThat(uploadSessionService.purgeExpired()).isGreaterThanOrEqualTo(2);

        assertThat(part(id)).doesNotExist();
        assertThat(orphan).doesNotExist();
        assertThat(jdbc.queryForObject("select count(*) from upload_sessions where id = ?", Long.class, UUID.fromString(id))).isZero();
    }

    private ResultActions create(final String bearerToken, final String checksum, final String name, final String mime, final long size)
            throws Exception {
        return mockMvc.perform(post(UPLOADS).header(HttpHeaders.AUTHORIZATION, bearer(bearerToken))
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                        {"checksum":"%s","fileName":"%s","mimeType":"%s","takenAt":"2026-05-01T10:15:30Z",\
                        "timeZone":"Europe/Berlin","deviceId":"dev1","size":%d}""".formatted(checksum, name, mime, size)));
    }

    private ResultActions chunk(final String bearerToken, final String id, final long offset, final byte[] bytes) throws Exception {
        return mockMvc.perform(put(UPLOADS + "/{id}", id).param("offset", Long.toString(offset))
                .header(HttpHeaders.AUTHORIZATION, bearer(bearerToken))
                .contentType(MediaType.APPLICATION_OCTET_STREAM)
                .content(bytes));
    }

    private static String sessionId(final ResultActions actions) throws Exception {
        return JsonPath.read(actions.andReturn().getResponse().getContentAsString(), "$.id");
    }

    private static Path part(final String id) {
        return storageRoot().resolve("tmp/uploads").resolve(id + ".part");
    }

    private String newUser() throws Exception {
        final String admin = loginAsAdmin();
        final String username = "up" + UUID.randomUUID().toString().substring(0, 8);
        mockMvc.perform(post("/api/v1/admin/users")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + admin)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"username":"%s","password":"password-123","displayName":"Uploader","admin":false}"""
                                .formatted(username)))
                .andExpect(status().isCreated());
        return login(username, "password-123");
    }

    private static String bearer(final String bearerToken) {
        return "Bearer " + bearerToken;
    }
}
