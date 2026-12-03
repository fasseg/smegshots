package net.objecthunter.smegshots;

import java.awt.Color;
import java.util.UUID;

import com.jayway.jsonpath.JsonPath;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.ResultActions;

import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.hasSize;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class TimelineJumpIT extends IntegrationTestBase {

    @Test
    void jumpToADayAndScrollBothWays() throws Exception {
        final String admin = loginAsAdmin();
        final String username = "jmp" + UUID.randomUUID().toString().substring(0, 8);
        mockMvc.perform(post("/api/v1/admin/users").header(HttpHeaders.AUTHORIZATION, "Bearer " + admin)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"username\":\"" + username + "\",\"password\":\"password-123\",\"displayName\":\"J\",\"admin\":false}"))
                .andExpect(status().isCreated());
        final String user = login(username, "password-123");
        // Times in UTC; Europe/Berlin local dates are the same calendar days at noon.
        upload(user, "d1.jpg", "2026-01-01T11:00:00Z", 1);
        upload(user, "d2.jpg", "2026-01-02T11:00:00Z", 2);
        upload(user, "d3a.jpg", "2026-01-03T09:00:00Z", 3);
        upload(user, "d3b.jpg", "2026-01-03T15:00:00Z", 4);
        upload(user, "d4.jpg", "2026-01-04T11:00:00Z", 5);
        upload(user, "d5.jpg", "2026-01-05T11:00:00Z", 6);

        mockMvc.perform(get("/api/v1/assets/days").header(HttpHeaders.AUTHORIZATION, "Bearer " + user))
                .andExpect(jsonPath("$[*].day").value(contains("2026-01-05", "2026-01-04", "2026-01-03", "2026-01-02", "2026-01-01")))
                .andExpect(jsonPath("$[2].count").value(2));

        final MvcResult jump = timeline(user, "day", "2026-01-03", 2)
                .andExpect(jsonPath("$.items[*].fileName").value(contains("d3b.jpg", "d3a.jpg")))
                .andExpect(jsonPath("$.nextCursor").isNotEmpty())
                .andExpect(jsonPath("$.prevCursor").isNotEmpty())
                .andReturn();
        final String older = JsonPath.read(jump.getResponse().getContentAsString(), "$.nextCursor");
        timeline(user, "cursor", older, 10).andExpect(jsonPath("$.items[*].fileName").value(contains("d2.jpg", "d1.jpg")));

        final String prev = JsonPath.read(jump.getResponse().getContentAsString(), "$.prevCursor");
        final MvcResult up = timeline(user, "newerThan", prev, 1)
                .andExpect(jsonPath("$.items[*].fileName").value(contains("d4.jpg")))
                .andExpect(jsonPath("$.prevCursor").isNotEmpty())
                .andReturn();
        final String prev2 = JsonPath.read(up.getResponse().getContentAsString(), "$.prevCursor");
        timeline(user, "newerThan", prev2, 5)
                .andExpect(jsonPath("$.items[*].fileName").value(contains("d5.jpg")))
                .andExpect(jsonPath("$.prevCursor").isEmpty());

        timeline(user, "day", "2026-01-10", 1).andExpect(jsonPath("$.items[*].fileName").value(contains("d5.jpg")));
        timeline(user, "day", "2025-12-01", 5).andExpect(jsonPath("$.items", hasSize(0)));
        timeline(user, "day", "2026-01-03", 5).andExpect(status().isOk());
        mockMvc.perform(get("/api/v1/assets").param("rating", "3").param("day", "2026-01-03").header(HttpHeaders.AUTHORIZATION, "Bearer " + user))
                .andExpect(jsonPath("$.items", hasSize(0)));
    }

    @Test
    void jumpAcrossOwnersInAMergedTimeline() throws Exception {
        final String admin = loginAsAdmin();
        final String ownerName = "jmo" + UUID.randomUUID().toString().substring(0, 8);
        final String partnerName = "jmp" + UUID.randomUUID().toString().substring(0, 8);
        final String ownerId = createUser(admin, ownerName);
        final String partnerId = createUser(admin, partnerName);
        final String owner = login(ownerName, "password-123");
        final String partner = login(partnerName, "password-123");
        upload(owner, "o1.jpg", "2026-01-01T11:00:00Z", 1);
        upload(partner, "p2.jpg", "2026-01-02T11:00:00Z", 2);
        upload(owner, "o3.jpg", "2026-01-03T11:00:00Z", 3);
        upload(partner, "p4.jpg", "2026-01-04T11:00:00Z", 4);
        mockMvc.perform(put("/api/v1/sharing/partners/{id}", partnerId).header(HttpHeaders.AUTHORIZATION, "Bearer " + owner))
                .andExpect(status().isCreated());
        mockMvc.perform(put("/api/v1/sharing/incoming/{id}", ownerId).header(HttpHeaders.AUTHORIZATION, "Bearer " + partner)
                .contentType(MediaType.APPLICATION_JSON).content("{\"showInTimeline\":true}")).andExpect(status().isOk());

        mockMvc.perform(get("/api/v1/assets/days").header(HttpHeaders.AUTHORIZATION, "Bearer " + partner))
                .andExpect(jsonPath("$[*].day").value(contains("2026-01-04", "2026-01-03", "2026-01-02", "2026-01-01")));
        final MvcResult jump = timeline(partner, "day", "2026-01-03", 2)
                .andExpect(jsonPath("$.items[*].fileName").value(contains("o3.jpg", "p2.jpg")))
                .andReturn();
        final String older = JsonPath.read(jump.getResponse().getContentAsString(), "$.nextCursor");
        timeline(partner, "cursor", older, 10).andExpect(jsonPath("$.items[*].fileName").value(contains("o1.jpg")));
        final String prev = JsonPath.read(jump.getResponse().getContentAsString(), "$.prevCursor");
        timeline(partner, "newerThan", prev, 10).andExpect(jsonPath("$.items[*].fileName").value(contains("p4.jpg")));

        // The same jump in the partner's view of the owner's library alone.
        mockMvc.perform(get("/api/v1/shared/{id}/assets", ownerId).param("day", "2026-01-02")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + partner))
                .andExpect(jsonPath("$.items[*].fileName").value(contains("o1.jpg")))
                .andExpect(jsonPath("$.prevCursor").isNotEmpty());
    }

    @Test
    void filterTimelineByMediaKind() throws Exception {
        final String admin = loginAsAdmin();
        final String username = "knd" + UUID.randomUUID().toString().substring(0, 8);
        createUser(admin, username);
        final String user = login(username, "password-123");
        upload(user, "p1.jpg", "2026-03-01T11:00:00Z", 1);
        uploadVideo(user, "v2.mp4", "2026-03-02T11:00:00Z");
        upload(user, "p3.jpg", "2026-03-03T09:00:00Z", 3);
        final String v3 = uploadVideo(user, "v3.mp4", "2026-03-03T15:00:00Z");
        uploadVideo(user, "v4.mp4", "2026-03-04T11:00:00Z");
        final String hiddenVideo = uploadVideo(user, "hv.mp4", "2026-03-05T11:00:00Z");
        mockMvc.perform(post("/api/v1/assets/rating").header(HttpHeaders.AUTHORIZATION, "Bearer " + user)
                .contentType(MediaType.APPLICATION_JSON).content("{\"ids\":[\"" + v3 + "\"],\"rating\":2}")).andExpect(status().isOk());
        mockMvc.perform(post("/api/v1/assets/hide").header(HttpHeaders.AUTHORIZATION, "Bearer " + user)
                .contentType(MediaType.APPLICATION_JSON).content("{\"ids\":[\"" + hiddenVideo + "\"]}")).andExpect(status().isOk());

        kind(user, "/api/v1/assets", "video").andExpect(jsonPath("$.items[*].fileName").value(contains("v4.mp4", "v3.mp4", "v2.mp4")));
        kind(user, "/api/v1/assets", "VIDEO").andExpect(jsonPath("$.items", hasSize(3)));
        kind(user, "/api/v1/assets", "Photo").andExpect(jsonPath("$.items[*].fileName").value(contains("p3.jpg", "p1.jpg")));
        kind(user, "/api/v1/assets", "all").andExpect(jsonPath("$.items", hasSize(5)));
        kind(user, "/api/v1/assets", "video", "rating", "2").andExpect(jsonPath("$.items[*].fileName").value(contains("v3.mp4")));
        kind(user, "/api/v1/assets", "photo", "rating", "2").andExpect(jsonPath("$.items", hasSize(0)));

        kind(user, "/api/v1/assets/days", "video")
                .andExpect(jsonPath("$[*].day").value(contains("2026-03-04", "2026-03-03", "2026-03-02")))
                .andExpect(jsonPath("$[1].count").value(1));
        kind(user, "/api/v1/assets/days", "photo").andExpect(jsonPath("$[*].day").value(contains("2026-03-03", "2026-03-01")));
        kind(user, "/api/v1/assets/days", "all").andExpect(jsonPath("$[1].count").value(2));
        kind(user, "/api/v1/assets/days", "video", "rating", "unrated").andExpect(jsonPath("$[*].day").value(contains("2026-03-04", "2026-03-02")));

        // Positions keep the filter.
        final MvcResult jump = kind(user, "/api/v1/assets", "video", "day", "2026-03-03", "limit", "1")
                .andExpect(jsonPath("$.items[*].fileName").value(contains("v3.mp4")))
                .andReturn();
        final String older = JsonPath.read(jump.getResponse().getContentAsString(), "$.nextCursor");
        final String prev = JsonPath.read(jump.getResponse().getContentAsString(), "$.prevCursor");
        kind(user, "/api/v1/assets", "video", "cursor", older).andExpect(jsonPath("$.items[*].fileName").value(contains("v2.mp4")));
        kind(user, "/api/v1/assets", "video", "newerThan", prev).andExpect(jsonPath("$.items[*].fileName").value(contains("v4.mp4")));
        kind(user, "/api/v1/assets", "photo", "day", "2026-03-02").andExpect(jsonPath("$.items[*].fileName").value(contains("p1.jpg")));

        // Hidden views.
        kind(user, "/api/v1/assets", "video", "hidden", "true").andExpect(jsonPath("$.items[*].fileName").value(contains("hv.mp4")));
        kind(user, "/api/v1/assets", "photo", "hidden", "true").andExpect(jsonPath("$.items", hasSize(0)));
        kind(user, "/api/v1/assets", "video", "includeHidden", "true").andExpect(jsonPath("$.items", hasSize(4)));
        kind(user, "/api/v1/assets/days", "video", "hidden", "true").andExpect(jsonPath("$[*].day").value(contains("2026-03-05")));

        mockMvc.perform(get("/api/v1/assets").param("kind", "raw").header(HttpHeaders.AUTHORIZATION, "Bearer " + user))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("kind must be photo, video or all"));
        mockMvc.perform(get("/api/v1/assets/days").param("kind", "videos").header(HttpHeaders.AUTHORIZATION, "Bearer " + user))
                .andExpect(status().isBadRequest());
    }

    /** GET with {@code kind} plus extra name/value pairs, expecting 200. */
    private ResultActions kind(final String token, final String path, final String kind, final String... params) throws Exception {
        final org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder request = get(path).param("kind", kind)
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + token);
        for (int i = 0; i < params.length; i += 2) {
            request.param(params[i], params[i + 1]);
        }
        return mockMvc.perform(request).andExpect(status().isOk());
    }

    private String uploadVideo(final String token, final String name, final String takenAt) throws Exception {
        final byte[] bytes = TestImages.utf8("fake video " + name + " " + UUID.randomUUID());
        final String json = "{\"checksum\":\"" + TestImages.sha256(bytes) + "\",\"fileName\":\"" + name
                + "\",\"mimeType\":\"video/mp4\",\"takenAt\":\"" + takenAt + "\",\"timeZone\":\"Europe/Berlin\"}";
        final MvcResult result = mockMvc.perform(multipart("/api/v1/assets")
                        .file(new MockMultipartFile("file", name, "video/mp4", bytes))
                        .file(new MockMultipartFile("metadata", "", MediaType.APPLICATION_JSON_VALUE, TestImages.utf8(json)))
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + token))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.mediaKind").value("VIDEO"))
                .andReturn();
        return JsonPath.read(result.getResponse().getContentAsString(), "$.id");
    }

    private String createUser(final String admin, final String username) throws Exception {
        final MvcResult result = mockMvc.perform(post("/api/v1/admin/users").header(HttpHeaders.AUTHORIZATION, "Bearer " + admin)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"username\":\"" + username + "\",\"password\":\"password-123\",\"displayName\":\"J\",\"admin\":false}"))
                .andExpect(status().isCreated()).andReturn();
        return JsonPath.read(result.getResponse().getContentAsString(), "$.id");
    }

    private ResultActions timeline(final String token, final String param, final String value, final int limit) throws Exception {
        return mockMvc.perform(get("/api/v1/assets").param(param, value).param("limit", String.valueOf(limit))
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + token))
                .andExpect(status().isOk());
    }

    private void upload(final String token, final String name, final String takenAt, final int seed) throws Exception {
        final byte[] bytes = TestImages.jpeg(20 + seed, 20, new Color(seed * 30, 80, 120));
        final String json = "{\"checksum\":\"" + TestImages.sha256(bytes) + "\",\"fileName\":\"" + name
                + "\",\"mimeType\":\"image/jpeg\",\"takenAt\":\"" + takenAt + "\",\"timeZone\":\"Europe/Berlin\"}";
        mockMvc.perform(multipart("/api/v1/assets")
                        .file(new MockMultipartFile("file", name, "image/jpeg", bytes))
                        .file(new MockMultipartFile("metadata", "", MediaType.APPLICATION_JSON_VALUE, TestImages.utf8(json)))
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + token))
                .andExpect(status().isCreated());
    }
}
