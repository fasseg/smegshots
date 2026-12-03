package net.objecthunter.smegshots;

import java.awt.Color;
import java.time.Instant;
import java.util.UUID;

import com.jayway.jsonpath.JsonPath;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.web.servlet.MvcResult;

import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.containsInAnyOrder;
import static org.hamcrest.Matchers.hasSize;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class AlbumIT extends IntegrationTestBase {

    @Test
    void albumLifecycle() throws Exception {
        final String admin = loginAsAdmin();
        final String username = "alb" + UUID.randomUUID().toString().substring(0, 8);
        mockMvc.perform(post("/api/v1/admin/users").header(HttpHeaders.AUTHORIZATION, "Bearer " + admin)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"username\":\"" + username + "\",\"password\":\"password-123\",\"displayName\":\"A\",\"admin\":false}"))
                .andExpect(status().isCreated());
        final String user = login(username, "password-123");
        final String older = upload(user, TestImages.jpeg(40, 30, Color.RED), "older.jpg", Instant.parse("2026-01-01T00:00:00Z"));
        final String newer = upload(user, TestImages.jpeg(30, 40, Color.BLUE), "newer.jpg", Instant.parse("2026-02-01T00:00:00Z"));
        final String foreign = upload(admin, TestImages.jpeg(20, 20, Color.GRAY), "foreign.jpg", Instant.parse("2026-03-01T00:00:00Z"));

        final MvcResult created = mockMvc.perform(post("/api/v1/albums").header(HttpHeaders.AUTHORIZATION, "Bearer " + user)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"name\":\" Holiday \",\"description\":\"\"}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.name").value("Holiday"))
                .andExpect(jsonPath("$.description").isEmpty())
                .andExpect(jsonPath("$.assetCount").value(0))
                .andExpect(jsonPath("$.coverAssetId").isEmpty())
                .andReturn();
        final String albumId = JsonPath.read(created.getResponse().getContentAsString(), "$.id");
        mockMvc.perform(post("/api/v1/albums").header(HttpHeaders.AUTHORIZATION, "Bearer " + user)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"name\":\"\"}"))
                .andExpect(status().isBadRequest());

        mockMvc.perform(post("/api/v1/albums/{id}/assets", albumId).header(HttpHeaders.AUTHORIZATION, "Bearer " + user)
                        .contentType(MediaType.APPLICATION_JSON).content(ids(older, newer, foreign)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.assetCount").value(2))
                .andExpect(jsonPath("$.coverAssetId").value(newer));
        mockMvc.perform(post("/api/v1/albums/{id}/assets", albumId).header(HttpHeaders.AUTHORIZATION, "Bearer " + user)
                        .contentType(MediaType.APPLICATION_JSON).content(ids(older)))
                .andExpect(jsonPath("$.assetCount").value(2));
        mockMvc.perform(get("/api/v1/albums/{id}/assets", albumId).param("limit", "1").header(HttpHeaders.AUTHORIZATION, "Bearer " + user))
                .andExpect(jsonPath("$.items", hasSize(1)))
                .andExpect(jsonPath("$.items[0].id").value(newer))
                .andExpect(jsonPath("$.nextCursor").isNotEmpty());
        mockMvc.perform(get("/api/v1/assets/{id}/albums", older).header(HttpHeaders.AUTHORIZATION, "Bearer " + user))
                .andExpect(jsonPath("$", hasSize(1)))
                .andExpect(jsonPath("$[0].id").value(albumId));

        mockMvc.perform(put("/api/v1/albums/{id}", albumId).header(HttpHeaders.AUTHORIZATION, "Bearer " + user)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"Summer\",\"description\":\"Beach\",\"coverAssetId\":\"" + older + "\"}"))
                .andExpect(jsonPath("$.name").value("Summer"))
                .andExpect(jsonPath("$.description").value("Beach"))
                .andExpect(jsonPath("$.coverAssetId").value(older));
        mockMvc.perform(put("/api/v1/albums/{id}", albumId).header(HttpHeaders.AUTHORIZATION, "Bearer " + user)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"Summer\",\"coverAssetId\":\"" + foreign + "\"}"))
                .andExpect(status().isBadRequest());

        mockMvc.perform(post("/api/v1/assets/trash").header(HttpHeaders.AUTHORIZATION, "Bearer " + user)
                        .contentType(MediaType.APPLICATION_JSON).content(ids(older)))
                .andExpect(status().isOk());
        mockMvc.perform(get("/api/v1/albums").header(HttpHeaders.AUTHORIZATION, "Bearer " + user))
                .andExpect(jsonPath("$", hasSize(1)))
                .andExpect(jsonPath("$[0].assetCount").value(1))
                .andExpect(jsonPath("$[0].coverAssetId").value(newer));
        mockMvc.perform(post("/api/v1/assets/restore").header(HttpHeaders.AUTHORIZATION, "Bearer " + user)
                        .contentType(MediaType.APPLICATION_JSON).content(ids(older)));
        mockMvc.perform(get("/api/v1/albums/{id}", albumId).header(HttpHeaders.AUTHORIZATION, "Bearer " + user))
                .andExpect(jsonPath("$.assetCount").value(2))
                .andExpect(jsonPath("$.coverAssetId").value(older));

        mockMvc.perform(post("/api/v1/albums/{id}/assets/remove", albumId).header(HttpHeaders.AUTHORIZATION, "Bearer " + user)
                        .contentType(MediaType.APPLICATION_JSON).content(ids(older)))
                .andExpect(jsonPath("$.assetCount").value(1))
                .andExpect(jsonPath("$.coverAssetId").value(newer));

        mockMvc.perform(get("/api/v1/albums/{id}", albumId).header(HttpHeaders.AUTHORIZATION, "Bearer " + admin))
                .andExpect(status().isNotFound());
        mockMvc.perform(delete("/api/v1/albums/{id}", albumId).header(HttpHeaders.AUTHORIZATION, "Bearer " + user))
                .andExpect(status().isNoContent());
        mockMvc.perform(get("/api/v1/albums").header(HttpHeaders.AUTHORIZATION, "Bearer " + user))
                .andExpect(jsonPath("$", hasSize(0)));
        mockMvc.perform(get("/api/v1/assets/{id}", newer).header(HttpHeaders.AUTHORIZATION, "Bearer " + user))
                .andExpect(status().isOk());
    }

    @Test
    void albumMembersFilterByMediaKind() throws Exception {
        final String admin = loginAsAdmin();
        final String username = "alk" + UUID.randomUUID().toString().substring(0, 8);
        mockMvc.perform(post("/api/v1/admin/users").header(HttpHeaders.AUTHORIZATION, "Bearer " + admin)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"username\":\"" + username + "\",\"password\":\"password-123\",\"displayName\":\"K\",\"admin\":false}"))
                .andExpect(status().isCreated());
        final String user = login(username, "password-123");
        final String plain = upload(user, TestImages.jpeg(41, 30, Color.RED), "plain.jpg", Instant.parse("2026-01-01T00:00:00Z"));
        final String starred = upload(user, TestImages.jpeg(42, 30, Color.GREEN), "starred.jpg", Instant.parse("2026-01-02T00:00:00Z"));
        final byte[] clip = TestImages.utf8("fake album video " + UUID.randomUUID());
        final String video = upload(user, clip, "clip.mp4", "video/mp4", Instant.parse("2026-01-03T00:00:00Z"));
        mockMvc.perform(post("/api/v1/assets/rating").header(HttpHeaders.AUTHORIZATION, "Bearer " + user)
                .contentType(MediaType.APPLICATION_JSON).content("{\"ids\":[\"" + starred + "\",\"" + video + "\"],\"rating\":3}"))
                .andExpect(status().isOk());
        final MvcResult created = mockMvc.perform(post("/api/v1/albums").header(HttpHeaders.AUTHORIZATION, "Bearer " + user)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"name\":\"Mixed\"}"))
                .andExpect(status().isCreated()).andReturn();
        final String albumId = JsonPath.read(created.getResponse().getContentAsString(), "$.id");
        mockMvc.perform(post("/api/v1/albums/{id}/assets", albumId).header(HttpHeaders.AUTHORIZATION, "Bearer " + user)
                .contentType(MediaType.APPLICATION_JSON).content(ids(plain, starred, video))).andExpect(status().isOk());

        mockMvc.perform(get("/api/v1/albums/{id}/assets", albumId).param("kind", "video").header(HttpHeaders.AUTHORIZATION, "Bearer " + user))
                .andExpect(jsonPath("$.items[*].id").value(contains(video)));
        mockMvc.perform(get("/api/v1/albums/{id}/assets", albumId).param("kind", "PHOTO").header(HttpHeaders.AUTHORIZATION, "Bearer " + user))
                .andExpect(jsonPath("$.items[*].id").value(contains(starred, plain)));
        mockMvc.perform(get("/api/v1/albums/{id}/assets", albumId).param("kind", "photo").param("limit", "1")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + user))
                .andExpect(jsonPath("$.items[*].id").value(contains(starred)))
                .andExpect(jsonPath("$.nextCursor").isNotEmpty());
        mockMvc.perform(get("/api/v1/albums/{id}/assets", albumId).param("kind", "photo").param("rating", "3")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + user))
                .andExpect(jsonPath("$.items[*].id").value(contains(starred)));
        mockMvc.perform(get("/api/v1/albums/{id}/assets", albumId).param("kind", "all").header(HttpHeaders.AUTHORIZATION, "Bearer " + user))
                .andExpect(jsonPath("$.items", hasSize(3)));
        mockMvc.perform(get("/api/v1/albums/{id}/asset-ids", albumId).param("kind", "photo").header(HttpHeaders.AUTHORIZATION, "Bearer " + user))
                .andExpect(jsonPath("$").value(containsInAnyOrder(plain, starred)));
        mockMvc.perform(get("/api/v1/albums/{id}/asset-ids", albumId).param("kind", "video").param("rating", "unrated")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + user))
                .andExpect(jsonPath("$", hasSize(0)));
        // Count and cover ignore the filter.
        mockMvc.perform(get("/api/v1/albums/{id}", albumId).param("kind", "photo").header(HttpHeaders.AUTHORIZATION, "Bearer " + user))
                .andExpect(jsonPath("$.assetCount").value(3))
                .andExpect(jsonPath("$.coverAssetId").value(video));
        mockMvc.perform(get("/api/v1/albums/{id}/assets", albumId).param("kind", "gif").header(HttpHeaders.AUTHORIZATION, "Bearer " + user))
                .andExpect(status().isBadRequest());
        mockMvc.perform(get("/api/v1/albums/{id}/asset-ids", albumId).param("kind", "").header(HttpHeaders.AUTHORIZATION, "Bearer " + user))
                .andExpect(jsonPath("$", hasSize(3)));
        mockMvc.perform(get("/api/v1/albums/{id}/asset-ids", albumId).param("kind", "image").header(HttpHeaders.AUTHORIZATION, "Bearer " + user))
                .andExpect(status().isBadRequest());
    }

    private String upload(final String token, final byte[] bytes, final String name, final Instant takenAt) throws Exception {
        return upload(token, bytes, name, "image/jpeg", takenAt);
    }

    private String upload(final String token, final byte[] bytes, final String name, final String mimeType, final Instant takenAt)
            throws Exception {
        final String json = "{\"checksum\":\"" + TestImages.sha256(bytes) + "\",\"fileName\":\"" + name
                + "\",\"mimeType\":\"" + mimeType + "\",\"takenAt\":\"" + takenAt + "\"}";
        final MvcResult result = mockMvc.perform(multipart("/api/v1/assets")
                        .file(new MockMultipartFile("file", name, mimeType, bytes))
                        .file(new MockMultipartFile("metadata", "", MediaType.APPLICATION_JSON_VALUE, TestImages.utf8(json)))
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + token))
                .andExpect(status().isCreated()).andReturn();
        return JsonPath.read(result.getResponse().getContentAsString(), "$.id");
    }

    private static String ids(final String... ids) {
        return "{\"ids\":[\"" + String.join("\",\"", ids) + "\"]}";
    }
}
