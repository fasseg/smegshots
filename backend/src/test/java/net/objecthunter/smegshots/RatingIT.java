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

import static org.hamcrest.Matchers.containsInAnyOrder;
import static org.hamcrest.Matchers.hasSize;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class RatingIT extends IntegrationTestBase {

    @Test
    void ratePhotosAndFilterTimelineAndAlbums() throws Exception {
        final String admin = loginAsAdmin();
        final String username = "rat" + UUID.randomUUID().toString().substring(0, 8);
        mockMvc.perform(post("/api/v1/admin/users").header(HttpHeaders.AUTHORIZATION, "Bearer " + admin)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"username\":\"" + username + "\",\"password\":\"password-123\",\"displayName\":\"R\",\"admin\":false}"))
                .andExpect(status().isCreated());
        final String user = login(username, "password-123");
        final String one = upload(user, TestImages.jpeg(30, 20, Color.RED), "one.jpg");
        final String two = upload(user, TestImages.jpeg(31, 20, Color.GREEN), "two.jpg");
        final String three = upload(user, TestImages.jpeg(32, 20, Color.BLUE), "three.jpg");
        final String none = upload(user, TestImages.jpeg(33, 20, Color.GRAY), "none.jpg");

        rate(user, 1, one);
        rate(user, 2, two);
        mockMvc.perform(post("/api/v1/assets/rating").header(HttpHeaders.AUTHORIZATION, "Bearer " + user)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"ids\":[\"" + three + "\"],\"rating\":3}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].rating").value(3));
        mockMvc.perform(post("/api/v1/assets/rating").header(HttpHeaders.AUTHORIZATION, "Bearer " + user)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"ids\":[\"" + three + "\"],\"rating\":6}"))
                .andExpect(status().isBadRequest());

        timeline(user, null).andExpect(jsonPath("$.items", hasSize(4)));
        timeline(user, "1").andExpect(jsonPath("$.items[*].id").value(containsInAnyOrder(one, two, three)));
        timeline(user, "2").andExpect(jsonPath("$.items[*].id").value(containsInAnyOrder(two, three)));
        timeline(user, "3").andExpect(jsonPath("$.items[*].id").value(containsInAnyOrder(three)));
        timeline(user, "unrated").andExpect(jsonPath("$.items[*].id").value(containsInAnyOrder(none)));
        timeline(user, "4").andExpect(jsonPath("$.items", hasSize(0)));
        timeline(user, "6").andExpect(status().isBadRequest());

        final MvcResult album = mockMvc.perform(post("/api/v1/albums").header(HttpHeaders.AUTHORIZATION, "Bearer " + user)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"name\":\"Best\"}"))
                .andExpect(status().isCreated()).andReturn();
        final String albumId = JsonPath.read(album.getResponse().getContentAsString(), "$.id");
        mockMvc.perform(post("/api/v1/albums/{id}/assets", albumId).header(HttpHeaders.AUTHORIZATION, "Bearer " + user)
                .contentType(MediaType.APPLICATION_JSON).content("{\"ids\":[\"" + one + "\",\"" + three + "\",\"" + none + "\"]}"));
        mockMvc.perform(get("/api/v1/albums/{id}/assets", albumId).param("rating", "2").header(HttpHeaders.AUTHORIZATION, "Bearer " + user))
                .andExpect(jsonPath("$.items[*].id").value(containsInAnyOrder(three)));
        mockMvc.perform(get("/api/v1/albums/{id}", albumId).header(HttpHeaders.AUTHORIZATION, "Bearer " + user))
                .andExpect(jsonPath("$.assetCount").value(3));
        mockMvc.perform(get("/api/v1/albums/{id}/asset-ids", albumId).header(HttpHeaders.AUTHORIZATION, "Bearer " + user))
                .andExpect(jsonPath("$").value(containsInAnyOrder(one, three, none)));
        mockMvc.perform(get("/api/v1/albums/{id}/asset-ids", albumId).param("rating", "1").header(HttpHeaders.AUTHORIZATION, "Bearer " + user))
                .andExpect(jsonPath("$").value(containsInAnyOrder(one, three)));

        rate(user, 5, two);
        timeline(user, "4").andExpect(jsonPath("$.items[*].id").value(containsInAnyOrder(two)));
        timeline(user, "5").andExpect(jsonPath("$.items[*].id").value(containsInAnyOrder(two)));
        rate(user, 2, two);

        rate(user, 0, three);
        timeline(user, "3").andExpect(jsonPath("$.items", hasSize(0)));
        mockMvc.perform(get("/api/v1/sync/changes").header(HttpHeaders.AUTHORIZATION, "Bearer " + user))
                .andExpect(jsonPath("$.items[?(@.id == '" + three + "')].rating").value(containsInAnyOrder(0)));
    }

    @Test
    void uploadTakesTheRatingEmbeddedInTheFile() throws Exception {
        final String admin = loginAsAdmin();
        final String username = "emb" + UUID.randomUUID().toString().substring(0, 8);
        mockMvc.perform(post("/api/v1/admin/users").header(HttpHeaders.AUTHORIZATION, "Bearer " + admin)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"username\":\"" + username + "\",\"password\":\"password-123\",\"displayName\":\"E\",\"admin\":false}"))
                .andExpect(status().isCreated());
        final String user = login(username, "password-123");
        final byte[] rated = TestExif.jpegWithXmp(TestImages.jpeg(34, 20, Color.ORANGE), "xmp:Rating=\"4\"");
        final String four = upload(user, rated, "four.jpg");
        final String plain = upload(user, TestImages.jpeg(35, 20, Color.PINK), "plain.jpg");

        mockMvc.perform(get("/api/v1/assets/{id}", four).header(HttpHeaders.AUTHORIZATION, "Bearer " + user))
                .andExpect(jsonPath("$.rating").value(4));
        timeline(user, "4").andExpect(jsonPath("$.items[*].id").value(containsInAnyOrder(four)));
        timeline(user, "unrated").andExpect(jsonPath("$.items[*].id").value(containsInAnyOrder(plain)));

        // The rating set in the app wins from then on: uploading the same file again changes nothing.
        rate(user, 1, four);
        mockMvc.perform(multipart("/api/v1/assets")
                        .file(new MockMultipartFile("file", "four.jpg", "image/jpeg", rated))
                        .file(new MockMultipartFile("metadata", "", MediaType.APPLICATION_JSON_VALUE, TestImages.utf8(
                                "{\"checksum\":\"" + TestImages.sha256(rated) + "\",\"fileName\":\"four.jpg\",\"mimeType\":\"image/jpeg\",\"takenAt\":\"2026-06-01T00:00:00Z\"}")))
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + user))
                .andExpect(jsonPath("$.id").value(four));
        mockMvc.perform(get("/api/v1/assets/{id}", four).header(HttpHeaders.AUTHORIZATION, "Bearer " + user))
                .andExpect(jsonPath("$.rating").value(1));
    }

    private void rate(final String token, final int rating, final String id) throws Exception {
        mockMvc.perform(post("/api/v1/assets/rating").header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"ids\":[\"" + id + "\"],\"rating\":" + rating + "}"))
                .andExpect(status().isOk());
    }

    private org.springframework.test.web.servlet.ResultActions timeline(final String token, final String rating) throws Exception {
        final org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder request = get("/api/v1/assets").header(HttpHeaders.AUTHORIZATION, "Bearer " + token);
        if (rating != null) {
            request.param("rating", rating);
        }
        return mockMvc.perform(request);
    }

    private String upload(final String token, final byte[] bytes, final String name) throws Exception {
        final String json = "{\"checksum\":\"" + TestImages.sha256(bytes) + "\",\"fileName\":\"" + name
                + "\",\"mimeType\":\"image/jpeg\",\"takenAt\":\"" + Instant.parse("2026-06-01T00:00:00Z") + "\"}";
        final MvcResult result = mockMvc.perform(multipart("/api/v1/assets")
                        .file(new MockMultipartFile("file", name, "image/jpeg", bytes))
                        .file(new MockMultipartFile("metadata", "", MediaType.APPLICATION_JSON_VALUE, TestImages.utf8(json)))
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + token))
                .andExpect(status().isCreated()).andReturn();
        return JsonPath.read(result.getResponse().getContentAsString(), "$.id");
    }
}
