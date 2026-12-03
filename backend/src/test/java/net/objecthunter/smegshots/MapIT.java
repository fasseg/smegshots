package net.objecthunter.smegshots;

import java.awt.Color;
import java.util.UUID;

import com.jayway.jsonpath.JsonPath;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import static org.hamcrest.Matchers.closeTo;
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.containsInAnyOrder;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.nullValue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class MapIT extends IntegrationTestBase {

    private static final String MAP = "/api/v1/assets/map";
    private static final String ITEMS = "/api/v1/assets/map/items";

    @Autowired
    private JdbcTemplate jdbc;

    private int seed;

    @Test
    void groupsByCellAndListsAClusterByItsBounds() throws Exception {
        final String user = newUser("map");
        final String munichOld = upload(user, "munich-old.jpg", "2026-01-01T11:00:00Z", 48.137, 11.575);
        final String munichNew = upload(user, "munich-new.jpg", "2026-01-02T11:00:00Z", 48.139, 11.577);
        final String berlin = upload(user, "berlin.jpg", "2026-01-03T11:00:00Z", 52.52, 13.405);
        upload(user, "nowhere.jpg", "2026-01-04T11:00:00Z", null, null);

        final MvcResult clusters = map(user, "cellLon", "1", "cellLat", "1")
                .andExpect(jsonPath("$", hasSize(2)))
                .andExpect(jsonPath("$[0].count").value(2))
                .andExpect(jsonPath("$[0].latitude").value(closeTo(48.138, 1e-9)))
                .andExpect(jsonPath("$[0].longitude").value(closeTo(11.576, 1e-9)))
                .andExpect(jsonPath("$[0].west").value(closeTo(11.575, 1e-9)))
                .andExpect(jsonPath("$[0].south").value(closeTo(48.137, 1e-9)))
                .andExpect(jsonPath("$[0].east").value(closeTo(11.577, 1e-9)))
                .andExpect(jsonPath("$[0].north").value(closeTo(48.139, 1e-9)))
                .andExpect(jsonPath("$[0].coverId").value(munichNew))
                .andExpect(jsonPath("$[0].coverVersion").isNumber())
                .andExpect(jsonPath("$[1].count").value(1))
                .andExpect(jsonPath("$[1].coverId").value(berlin))
                .andReturn();

        // The bounds as the answer printed them list exactly the cluster's members, page by page.
        final String json = clusters.getResponse().getContentAsString();
        final String[] bounds = {
                "west", JsonPath.read(json, "$[0].west").toString(), "south", JsonPath.read(json, "$[0].south").toString(),
                "east", JsonPath.read(json, "$[0].east").toString(), "north", JsonPath.read(json, "$[0].north").toString()};
        final MvcResult first = items(user, with(bounds, "limit", "1"))
                .andExpect(jsonPath("$.items[*].id").value(contains(munichNew)))
                .andExpect(jsonPath("$.items[0].latitude").value(closeTo(48.139, 1e-9)))
                .andExpect(jsonPath("$.nextCursor").isNotEmpty())
                .andReturn();
        final String cursor = JsonPath.read(first.getResponse().getContentAsString(), "$.nextCursor");
        items(user, with(bounds, "limit", "1", "cursor", cursor))
                .andExpect(jsonPath("$.items[*].id").value(contains(munichOld)))
                .andExpect(jsonPath("$.nextCursor").value(nullValue()));

        // One cell for the whole world, and a box that leaves Munich out.
        map(user, "cellLon", "360", "cellLat", "180")
                .andExpect(jsonPath("$", hasSize(1)))
                .andExpect(jsonPath("$[0].count").value(3));
        map(user, "cellLon", "1", "cellLat", "1", "west", "13", "south", "52", "east", "14", "north", "53")
                .andExpect(jsonPath("$[*].coverId").value(contains(berlin)));
        items(user).andExpect(jsonPath("$.items[*].id").value(contains(berlin, munichNew, munichOld)));

        perform(post("/api/v1/assets/trash"), user, ids(berlin)).andExpect(status().isOk());
        map(user, "cellLon", "1", "cellLat", "1").andExpect(jsonPath("$[*].coverId").value(contains(munichNew)));
        items(user).andExpect(jsonPath("$.items[*].id").value(contains(munichNew, munichOld)));
    }

    @Test
    void hiddenItemsNeedIncludeHidden() throws Exception {
        final String user = newUser("maph");
        final String shown = upload(user, "shown.jpg", "2026-02-01T11:00:00Z", 40.4168, -3.7038);
        final String secret = upload(user, "secret.jpg", "2026-02-02T11:00:00Z", 40.4170, -3.7040);
        perform(post("/api/v1/assets/hide"), user, ids(secret)).andExpect(status().isOk());

        map(user, "cellLon", "1", "cellLat", "1")
                .andExpect(jsonPath("$", hasSize(1)))
                .andExpect(jsonPath("$[0].count").value(1))
                .andExpect(jsonPath("$[0].coverId").value(shown));
        map(user, "cellLon", "1", "cellLat", "1", "includeHidden", "true")
                .andExpect(jsonPath("$[0].count").value(2))
                .andExpect(jsonPath("$[0].coverId").value(secret));
        items(user).andExpect(jsonPath("$.items[*].id").value(contains(shown)));
        items(user, "includeHidden", "true").andExpect(jsonPath("$.items[*].id").value(contains(secret, shown)));
    }

    @Test
    void aPartnersItemsAppearOnlyWhenSharedIntoTheTimeline() throws Exception {
        final String admin = loginAsAdmin();
        final String ownerName = "mapo" + UUID.randomUUID().toString().substring(0, 8);
        final String partnerName = "mapp" + UUID.randomUUID().toString().substring(0, 8);
        final String ownerId = createUser(admin, ownerName);
        final String partnerId = createUser(admin, partnerName);
        final String owner = login(ownerName, "password-123");
        final String partner = login(partnerName, "password-123");
        final String paris = upload(owner, "paris.jpg", "2026-03-01T11:00:00Z", 48.8566, 2.3522);
        final String lyon = upload(owner, "lyon.jpg", "2026-03-02T11:00:00Z", 45.764, 4.8357);
        final String own = upload(partner, "own.jpg", "2026-03-03T11:00:00Z", 43.2965, 5.3698);

        map(partner, "cellLon", "1", "cellLat", "1").andExpect(jsonPath("$[*].coverId").value(contains(own)));

        mockMvc.perform(put("/api/v1/sharing/partners/{id}", partnerId).header(HttpHeaders.AUTHORIZATION, "Bearer " + owner))
                .andExpect(status().is2xxSuccessful());
        map(partner, "cellLon", "1", "cellLat", "1").andExpect(jsonPath("$[*].coverId").value(contains(own)));

        mockMvc.perform(put("/api/v1/sharing/incoming/{id}", ownerId).header(HttpHeaders.AUTHORIZATION, "Bearer " + partner)
                .contentType(MediaType.APPLICATION_JSON).content("{\"showInTimeline\":true}")).andExpect(status().isOk());
        map(partner, "cellLon", "1", "cellLat", "1").andExpect(jsonPath("$[*].coverId").value(containsInAnyOrder(own, paris, lyon)));
        items(partner).andExpect(jsonPath("$.items[*].id").value(contains(own, lyon, paris)))
                .andExpect(jsonPath("$.items[1].shared").value(true));

        // What the owner hides is never the partner's to see, whatever the partner asks for.
        perform(post("/api/v1/assets/hide"), owner, ids(lyon)).andExpect(status().isOk());
        map(partner, "cellLon", "1", "cellLat", "1", "includeHidden", "true")
                .andExpect(jsonPath("$[*].coverId").value(containsInAnyOrder(own, paris)));
        items(partner, "includeHidden", "true").andExpect(jsonPath("$.items[*].id").value(contains(own, paris)));
        // The owner's map never shows the partner's items: sharing goes one way.
        map(owner, "cellLon", "1", "cellLat", "1").andExpect(jsonPath("$[*].coverId").value(contains(paris)));
    }

    @Test
    void aBoxMayCrossTheAntimeridian() throws Exception {
        final String user = newUser("mapa");
        final String fiji = upload(user, "fiji.jpg", "2026-04-01T11:00:00Z", -17.7, 179.5);
        final String tonga = upload(user, "tonga.jpg", "2026-04-02T11:00:00Z", -17.6, -179.5);
        upload(user, "greenwich.jpg", "2026-04-03T11:00:00Z", -17.5, 0.5);

        // Cells never span the line, so the two sides stay two clusters.
        map(user, "cellLon", "1", "cellLat", "1", "west", "179", "south", "-20", "east", "-179", "north", "-10")
                .andExpect(jsonPath("$[*].coverId").value(containsInAnyOrder(fiji, tonga)));
        items(user, "west", "179", "south", "-20", "east", "-179", "north", "-10")
                .andExpect(jsonPath("$.items[*].id").value(contains(tonga, fiji)));
        map(user, "cellLon", "1", "cellLat", "1", "west", "-179", "south", "-20", "east", "179", "north", "-10")
                .andExpect(jsonPath("$", hasSize(1)))
                .andExpect(jsonPath("$[0].longitude").value(closeTo(0.5, 1e-9)));
        // The edges of the world land in the last cells.
        map(user, "cellLon", "90", "cellLat", "90").andExpect(jsonPath("$", hasSize(3)));
    }

    @Test
    void aClusterWithoutAnyThumbnailHasNoCover() throws Exception {
        final String user = newUser("mapv");
        final String video = uploadVideo(user, "clip.mp4", "2026-05-01T11:00:00Z");
        map(user, "cellLon", "1", "cellLat", "1").andExpect(jsonPath("$", hasSize(0)));

        // As the server stores it once it has read the position from the file.
        jdbc.update("update assets set latitude = 35.6762, longitude = 139.6503 where id = ?", UUID.fromString(video));
        map(user, "cellLon", "1", "cellLat", "1")
                .andExpect(jsonPath("$", hasSize(1)))
                .andExpect(jsonPath("$[0].count").value(1))
                .andExpect(jsonPath("$[0].coverId").value(nullValue()))
                .andExpect(jsonPath("$[0].coverVersion").value(nullValue()));
        items(user).andExpect(jsonPath("$.items[*].id").value(contains(video)));

        // A photo in the same cell becomes the cover although the video is newer.
        final String photo = upload(user, "tokyo.jpg", "2026-04-01T11:00:00Z", 35.68, 139.65);
        map(user, "cellLon", "1", "cellLat", "1")
                .andExpect(jsonPath("$[0].count").value(2))
                .andExpect(jsonPath("$[0].coverId").value(photo));
    }

    @Test
    void rejectsBadCellsAndBoxes() throws Exception {
        final String user = newUser("mapb");
        mockMvc.perform(get(MAP).param("cellLon", "1").param("cellLat", "1")).andExpect(status().isUnauthorized());
        mockMvc.perform(get(ITEMS)).andExpect(status().isUnauthorized());
        mockMvc.perform(authorized(get(MAP), user).param("cellLon", "1")).andExpect(status().isBadRequest());
        for (final String[] cell : new String[][] {{"0", "1"}, {"1", "0"}, {"-1", "1"}, {"361", "1"}, {"1", "181"}, {"NaN", "1"}}) {
            mockMvc.perform(authorized(get(MAP), user).param("cellLon", cell[0]).param("cellLat", cell[1]))
                    .andExpect(status().isBadRequest());
        }
        final String[][] boxes = {
                {"west", "1"},
                {"west", "1", "south", "2", "east", "3"},
                {"west", "1", "south", "5", "east", "3", "north", "4"},
                {"west", "-181", "south", "1", "east", "3", "north", "4"},
                {"west", "1", "south", "1", "east", "3", "north", "91"}};
        for (final String[] box : boxes) {
            final MockHttpServletRequestBuilder clusters = authorized(get(MAP), user).param("cellLon", "1").param("cellLat", "1");
            final MockHttpServletRequestBuilder list = authorized(get(ITEMS), user);
            for (int i = 0; i < box.length; i += 2) {
                clusters.param(box[i], box[i + 1]);
                list.param(box[i], box[i + 1]);
            }
            mockMvc.perform(clusters).andExpect(status().isBadRequest());
            mockMvc.perform(list).andExpect(status().isBadRequest());
        }
    }

    private static String[] with(final String[] params, final String... more) {
        final String[] all = new String[params.length + more.length];
        System.arraycopy(params, 0, all, 0, params.length);
        System.arraycopy(more, 0, all, params.length, more.length);
        return all;
    }

    private ResultActions map(final String token, final String... params) throws Exception {
        return mockMvc.perform(withParams(authorized(get(MAP), token), params)).andExpect(status().isOk());
    }

    private ResultActions items(final String token, final String... params) throws Exception {
        return mockMvc.perform(withParams(authorized(get(ITEMS), token), params)).andExpect(status().isOk());
    }

    private static MockHttpServletRequestBuilder withParams(final MockHttpServletRequestBuilder request, final String... params) {
        for (int i = 0; i < params.length; i += 2) {
            request.param(params[i], params[i + 1]);
        }
        return request;
    }

    private static MockHttpServletRequestBuilder authorized(final MockHttpServletRequestBuilder request, final String token) {
        return request.header(HttpHeaders.AUTHORIZATION, "Bearer " + token);
    }

    private ResultActions perform(final MockHttpServletRequestBuilder request, final String token, final String body) throws Exception {
        return mockMvc.perform(authorized(request, token).contentType(MediaType.APPLICATION_JSON).content(body));
    }

    private static String ids(final String... ids) {
        return "{\"ids\":[\"" + String.join("\",\"", ids) + "\"]}";
    }

    private String newUser(final String prefix) throws Exception {
        final String username = prefix + UUID.randomUUID().toString().substring(0, 8);
        createUser(loginAsAdmin(), username);
        return login(username, "password-123");
    }

    private String createUser(final String admin, final String username) throws Exception {
        final MvcResult result = mockMvc.perform(post("/api/v1/admin/users").header(HttpHeaders.AUTHORIZATION, "Bearer " + admin)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"username\":\"" + username + "\",\"password\":\"password-123\",\"displayName\":\"M\",\"admin\":false}"))
                .andExpect(status().isCreated()).andReturn();
        return JsonPath.read(result.getResponse().getContentAsString(), "$.id");
    }

    /** A photo taken at the given position, or without one for nulls; returns its id. */
    private String upload(final String token, final String name, final String takenAt, final Double latitude, final Double longitude)
            throws Exception {
        seed++;
        final byte[] plain = TestImages.jpeg(20 + seed, 20, new Color((seed * 37) % 256, 80, 120));
        final byte[] bytes = latitude == null
                ? plain
                : TestExif.jpegWithExif(plain, TestExif.tiff(new TestExif.Ifd()
                        .children(TestExif.GPS_IFD, TestExif.gpsPosition(latitude, longitude))));
        final String json = "{\"checksum\":\"" + TestImages.sha256(bytes) + "\",\"fileName\":\"" + name
                + "\",\"mimeType\":\"image/jpeg\",\"takenAt\":\"" + takenAt + "\",\"timeZone\":\"Europe/Berlin\"}";
        final MvcResult result = mockMvc.perform(multipart("/api/v1/assets")
                        .file(new MockMultipartFile("file", name, "image/jpeg", bytes))
                        .file(new MockMultipartFile("metadata", "", MediaType.APPLICATION_JSON_VALUE, TestImages.utf8(json)))
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + token))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.latitude").value(latitude == null ? nullValue() : closeTo(latitude, 1e-9)))
                .andExpect(jsonPath("$.longitude").value(longitude == null ? nullValue() : closeTo(longitude, 1e-9)))
                .andReturn();
        return JsonPath.read(result.getResponse().getContentAsString(), "$.id");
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
                .andReturn();
        return JsonPath.read(result.getResponse().getContentAsString(), "$.id");
    }
}
