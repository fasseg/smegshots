package net.objecthunter.smegshots;

import java.awt.Color;
import java.time.Instant;
import java.util.Map;
import java.util.UUID;

import com.jayway.jsonpath.JsonPath;
import net.objecthunter.smegshots.config.SmegshotsProperties;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.context.properties.bind.Binder;
import org.springframework.boot.context.properties.source.MapConfigurationPropertySource;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.ResultMatcher;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import static org.assertj.core.api.Assertions.assertThat;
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

/** Hidden content is a visibility flag: lists exclude it unless {@code includeHidden=true}; no server-side lock. */
class HiddenIT extends IntegrationTestBase {

    private static final String SHOW_HIDDEN = "X-Show-Hidden";

    @Autowired
    private JdbcTemplate jdbc;

    @Test
    void listsExcludeHiddenByDefaultAndIncludeItOnRequest() throws Exception {
        final String admin = loginAsAdmin();
        final String username = "hmx" + UUID.randomUUID().toString().substring(0, 8);
        createUser(admin, username);
        final String user = login(username, "password-123");
        final String open = upload(user, TestImages.jpeg(44, 34, Color.CYAN), "open.jpg");
        final String secret = upload(user, TestImages.jpeg(45, 35, Color.MAGENTA), "secret.jpg");
        final String vaulted = upload(user, TestImages.jpeg(46, 36, Color.GRAY), "vaulted.jpg");
        final String bin = upload(user, TestImages.jpeg(47, 37, Color.WHITE), "bin.jpg");
        final String gone = upload(user, TestImages.jpeg(48, 38, Color.BLACK), "gone.jpg");
        final String mixed = createAlbum(user, "Mixed");
        perform(post("/api/v1/albums/{id}/assets", mixed), user, ids(open, secret)).andExpect(status().isOk());
        perform(post("/api/v1/assets/hide"), user, ids(secret, gone)).andExpect(status().isOk());
        perform(post("/api/v1/assets/trash"), user, ids(bin, gone)).andExpect(status().isOk());
        final String vault = JsonPath.read(perform(post("/api/v1/albums"), user, "{\"name\":\"Vault\",\"hidden\":true}")
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.hidden").value(true))
                .andReturn().getResponse().getContentAsString(), "$.id");
        // Joining a hidden album hides the asset; it then also sits in the normal album.
        perform(post("/api/v1/albums/{id}/assets", vault), user, ids(vaulted)).andExpect(status().isOk());
        perform(post("/api/v1/albums/{id}/assets", mixed), user, ids(vaulted)).andExpect(status().isOk());

        // A fresh session needs nothing to see hidden content, and the old header changes nothing.
        final String other = login(username, "password-123");

        // Timeline and days.
        read(get("/api/v1/assets"), other).andExpect(jsonPath("$.items[*].id").value(contains(open)));
        read(get("/api/v1/assets").header(SHOW_HIDDEN, "1"), other).andExpect(jsonPath("$.items[*].id").value(contains(open)));
        read(get("/api/v1/assets").param("includeHidden", "true"), other)
                .andExpect(jsonPath("$.items[*].id").value(containsInAnyOrder(open, secret, vaulted)));
        read(get("/api/v1/assets").param("hidden", "true"), other)
                .andExpect(jsonPath("$.items[*].id").value(containsInAnyOrder(secret, vaulted)));
        read(get("/api/v1/assets/days"), other).andExpect(jsonPath("$[0].count").value(1));
        read(get("/api/v1/assets/days").param("includeHidden", "true"), other).andExpect(jsonPath("$[0].count").value(3));
        read(get("/api/v1/assets/days").param("hidden", "true"), other).andExpect(jsonPath("$[0].count").value(2));

        // Album list, single album, members.
        read(get("/api/v1/albums"), other)
                .andExpect(jsonPath("$[*].name").value(contains("Mixed")))
                .andExpect(jsonPath("$[0].assetCount").value(1));
        read(get("/api/v1/albums").param("includeHidden", "true"), other)
                .andExpect(jsonPath("$[*].name").value(contains("Mixed", "Vault")))
                .andExpect(jsonPath("$[0].assetCount").value(3))
                .andExpect(jsonPath("$[0].hidden").value(false))
                .andExpect(jsonPath("$[1].assetCount").value(1))
                .andExpect(jsonPath("$[1].hidden").value(true))
                .andExpect(jsonPath("$[1].coverAssetId").value(vaulted));
        read(get("/api/v1/albums").param("hidden", "true"), other).andExpect(jsonPath("$[*].name").value(contains("Vault")));
        read(get("/api/v1/albums/{id}", mixed), other).andExpect(jsonPath("$.assetCount").value(1));
        read(get("/api/v1/albums/{id}", mixed).param("includeHidden", "true"), other).andExpect(jsonPath("$.assetCount").value(3));
        read(get("/api/v1/albums/{id}/assets", mixed), other).andExpect(jsonPath("$.items[*].id").value(contains(open)));
        read(get("/api/v1/albums/{id}/assets", mixed).param("includeHidden", "true"), other)
                .andExpect(jsonPath("$.items[*].id").value(containsInAnyOrder(open, secret, vaulted)));
        read(get("/api/v1/albums/{id}/asset-ids", mixed), other).andExpect(jsonPath("$").value(contains(open)));
        read(get("/api/v1/albums/{id}/asset-ids", mixed).param("includeHidden", "true"), other)
                .andExpect(jsonPath("$").value(containsInAnyOrder(open, secret, vaulted)));
        read(get("/api/v1/albums/{id}/assets", vault), other).andExpect(jsonPath("$.items[*].id").value(contains(vaulted)));

        // Albums of an asset.
        read(get("/api/v1/assets/{id}/albums", vaulted), other)
                .andExpect(jsonPath("$[*].name").value(contains("Mixed")))
                .andExpect(jsonPath("$[0].assetCount").value(1));
        read(get("/api/v1/assets/{id}/albums", vaulted).param("includeHidden", "true"), other)
                .andExpect(jsonPath("$[*].name").value(containsInAnyOrder("Mixed", "Vault")))
                .andExpect(jsonPath("$[?(@.name == 'Mixed')].assetCount").value(contains(3)));

        // Trash.
        read(get("/api/v1/trash"), other).andExpect(jsonPath("$.items[*].id").value(contains(bin)));
        read(get("/api/v1/trash").param("includeHidden", "true"), other)
                .andExpect(jsonPath("$.items[*].id").value(containsInAnyOrder(bin, gone)));

        // Never a 403, whatever combination is sent.
        for (final String path : new String[] {"/api/v1/assets", "/api/v1/assets/days", "/api/v1/albums", "/api/v1/albums/" + mixed,
                "/api/v1/albums/" + vault, "/api/v1/albums/" + mixed + "/assets", "/api/v1/albums/" + mixed + "/asset-ids",
                "/api/v1/trash", "/api/v1/assets/" + vaulted + "/albums"}) {
            read(get(path).param("includeHidden", "true").header(SHOW_HIDDEN, "1"), other);
            read(get(path).param("includeHidden", "true").header(SHOW_HIDDEN, "0"), other);
        }
    }

    @Test
    void ownerReadsAndChangesHiddenContentDirectlyFromAnySession() throws Exception {
        final String admin = loginAsAdmin();
        final String username = "hid" + UUID.randomUUID().toString().substring(0, 8);
        createUser(admin, username);
        final String user = login(username, "password-123");
        final String secret = upload(user, TestImages.jpeg(40, 30, Color.PINK), "secret.jpg");
        final String extra = upload(user, TestImages.jpeg(36, 24, Color.ORANGE), "extra.jpg");
        final String albumId = createAlbum(user, "Private");
        perform(post("/api/v1/albums/{id}/assets", albumId), user, ids(secret)).andExpect(status().isOk());
        perform(post("/api/v1/assets/hide"), user, ids(secret)).andExpect(jsonPath("$[0].hidden").value(true));
        perform(post("/api/v1/albums/{id}/hide", albumId), user, null)
                .andExpect(jsonPath("$.hidden").value(true))
                .andExpect(jsonPath("$.assetCount").value(1));
        final String other = login(username, "password-123");

        // Direct reads.
        read(get("/api/v1/assets/{id}", secret), other).andExpect(jsonPath("$.hidden").value(true));
        for (final String file : new String[] {"original", "preview", "thumbnail", "tv", "metadata"}) {
            read(get("/api/v1/assets/{id}/" + file, secret), other);
        }
        read(get("/api/v1/albums/{id}", albumId), other)
                .andExpect(jsonPath("$.hidden").value(true))
                .andExpect(jsonPath("$.assetCount").value(1));
        read(get("/api/v1/albums/{id}/assets", albumId), other).andExpect(jsonPath("$.items[*].id").value(contains(secret)));
        read(get("/api/v1/albums/{id}/asset-ids", albumId), other).andExpect(jsonPath("$").value(contains(secret)));

        // Mutations need no unlock.
        perform(post("/api/v1/assets/rating"), other, "{\"ids\":[\"" + secret + "\"],\"rating\":2}")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].rating").value(2));
        perform(post("/api/v1/albums/{id}/assets", albumId), other, ids(extra)).andExpect(status().isOk());
        read(get("/api/v1/assets/{id}", extra), other).andExpect(jsonPath("$.hidden").value(true));
        perform(post("/api/v1/albums/{id}/assets/remove", albumId), other, ids(extra))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.assetCount").value(1));
        read(get("/api/v1/assets/{id}", extra), other).andExpect(jsonPath("$.hidden").value(true));
        perform(post("/api/v1/albums"), other, "{\"name\":\"Vault\",\"hidden\":true}")
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.hidden").value(true));
        perform(post("/api/v1/assets/trash"), other, ids(extra)).andExpect(jsonPath("$[0].status").value("TRASHED"));
        perform(post("/api/v1/assets/restore"), other, ids(extra)).andExpect(jsonPath("$[0].status").value("ACTIVE"));
        perform(post("/api/v1/albums/{id}/unhide", albumId), other, null).andExpect(jsonPath("$.hidden").value(false));
        perform(post("/api/v1/assets/unhide"), other, ids(secret, extra))
                .andExpect(jsonPath("$[*].hidden").value(contains(false, false)));
        read(get("/api/v1/assets"), other).andExpect(jsonPath("$.items", hasSize(2)));
        perform(post("/api/v1/assets/hide"), other, ids(extra)).andExpect(jsonPath("$[0].hidden").value(true));
        read(get("/api/v1/assets"), other).andExpect(jsonPath("$.items[*].id").value(contains(secret)));
    }

    @Test
    void hiddenContentIsNeverSharedWhateverThePartnerSends() throws Exception {
        final String admin = loginAsAdmin();
        final String ownerName = "hio" + UUID.randomUUID().toString().substring(0, 8);
        final String partnerName = "hip" + UUID.randomUUID().toString().substring(0, 8);
        final String ownerId = createUser(admin, ownerName);
        final String partnerId = createUser(admin, partnerName);
        final String owner = login(ownerName, "password-123");
        final String partner = login(partnerName, "password-123");
        final String shown = upload(owner, TestImages.jpeg(41, 31, Color.GREEN), "shown.jpg");
        final String secret = upload(owner, TestImages.jpeg(42, 32, Color.RED), "secret.jpg");
        final String member = upload(owner, TestImages.jpeg(43, 33, Color.BLUE), "member.jpg");
        final String mixed = createAlbum(owner, "Mixed");
        final String vault = createAlbum(owner, "Vault");
        perform(post("/api/v1/albums/{id}/assets", mixed), owner, ids(shown, secret)).andExpect(status().isOk());
        perform(post("/api/v1/albums/{id}/assets", vault), owner, ids(member)).andExpect(status().isOk());
        perform(post("/api/v1/albums/{id}/hide", vault), owner, null).andExpect(status().isOk());
        perform(post("/api/v1/assets/hide"), owner, ids(secret)).andExpect(status().isOk());
        read(put("/api/v1/sharing/partners/{id}", partnerId), owner, status().isCreated());
        perform(put("/api/v1/sharing/incoming/{id}", ownerId), partner, "{\"showInTimeline\":true}").andExpect(status().isOk());

        for (final String id : new String[] {secret, member}) {
            for (final String suffix : new String[] {"", "/original", "/thumbnail", "/preview", "/tv", "/metadata", "/edit/image"}) {
                read(get("/api/v1/assets/{id}" + suffix, id).param("includeHidden", "true").header(SHOW_HIDDEN, "1"), partner,
                        status().isNotFound());
            }
        }
        read(get("/api/v1/albums/{id}", vault).param("includeHidden", "true"), partner, status().isNotFound());
        read(get("/api/v1/albums/{id}/assets", vault).param("includeHidden", "true"), partner, status().isNotFound());
        read(get("/api/v1/albums/{id}", mixed).param("includeHidden", "true"), partner).andExpect(jsonPath("$.assetCount").value(1));
        read(get("/api/v1/albums/{id}/assets", mixed).param("includeHidden", "true"), partner)
                .andExpect(jsonPath("$.items[*].id").value(contains(shown)));
        read(get("/api/v1/albums/{id}/asset-ids", mixed).param("includeHidden", "true"), partner)
                .andExpect(jsonPath("$").value(contains(shown)));
        read(get("/api/v1/assets/{id}/albums", secret).param("includeHidden", "true"), partner).andExpect(jsonPath("$", hasSize(0)));
        read(get("/api/v1/assets").param("includeHidden", "true").header(SHOW_HIDDEN, "1"), partner)
                .andExpect(jsonPath("$.items[*].id").value(contains(shown)));
        read(get("/api/v1/assets/days").param("includeHidden", "true"), partner).andExpect(jsonPath("$[0].count").value(1));
        read(get("/api/v1/assets").param("hidden", "true"), partner).andExpect(jsonPath("$.items", hasSize(0)));
        read(get("/api/v1/albums").param("includeHidden", "true"), partner).andExpect(jsonPath("$", hasSize(0)));
        read(get("/api/v1/shared/{id}/albums", ownerId).param("includeHidden", "true"), partner)
                .andExpect(jsonPath("$[*].name").value(contains("Mixed")));
        read(get("/api/v1/shared/{id}/assets", ownerId).param("includeHidden", "true"), partner)
                .andExpect(jsonPath("$.items[*].id").value(contains(shown)));
        read(get("/api/v1/shared/{id}/changes", ownerId), partner).andExpect(jsonPath("$.items[*].id").value(contains(shown)));
        // Partners cannot change the owner's hidden content either.
        perform(post("/api/v1/assets/unhide"), partner, ids(secret)).andExpect(jsonPath("$", hasSize(0)));
        read(get("/api/v1/assets/{id}", secret), owner).andExpect(jsonPath("$.hidden").value(true));
    }

    @Test
    void deprecatedPinEndpointsAndFieldsAreNoOps() throws Exception {
        final String admin = loginAsAdmin();
        final String username = "tag" + UUID.randomUUID().toString().substring(0, 8);
        createUser(admin, username);
        final String user = login(username, "password-123");
        expectLegacyMe(read(get("/api/v1/me"), user));

        expectLegacyMe(perform(post("/api/v1/me/hidden/unlock"), user, "{\"pin\":\"0000\"}").andExpect(status().isOk()));
        expectLegacyMe(perform(post("/api/v1/me/hidden/unlock"), user, null).andExpect(status().isOk()));
        expectLegacyMe(perform(post("/api/v1/me/hidden/lock"), user, null).andExpect(status().isOk()));
        expectLegacyMe(perform(put("/api/v1/me/hidden-pin"), user, "{\"newPin\":\"12ab\"}").andExpect(status().isOk()));
        expectLegacyMe(perform(put("/api/v1/me/hidden-pin"), user, "{\"currentPin\":\"1\",\"newPin\":\"2468\"}")
                .andExpect(status().isOk()));
        expectLegacyMe(perform(put("/api/v1/me/hidden-pin"), user, null).andExpect(status().isOk()));

        // Nothing got locked: other sessions still list hidden content and read it directly.
        final String secret = upload(user, TestImages.jpeg(39, 29, Color.LIGHT_GRAY), "secret.jpg");
        perform(post("/api/v1/assets/hide"), user, ids(secret)).andExpect(status().isOk());
        perform(post("/api/v1/me/hidden/lock"), user, null).andExpect(status().isOk());
        final String other = login(username, "password-123");
        expectLegacyMe(read(get("/api/v1/me").header(SHOW_HIDDEN, "1"), other));
        read(get("/api/v1/assets").param("includeHidden", "true"), user).andExpect(jsonPath("$.items[*].id").value(contains(secret)));
        read(get("/api/v1/assets").param("includeHidden", "true"), other).andExpect(jsonPath("$.items[*].id").value(contains(secret)));
        read(get("/api/v1/assets/{id}/thumbnail", secret), other);
    }

    @Test
    void migrationDropsTheServerSideLockAndOldSettingIsTolerated() {
        assertThat(columnExists("users", "hidden_pin_hash")).isFalse();
        assertThat(columnExists("api_tokens", "hidden_unlocked_until")).isFalse();
        assertThat(columnExists("assets", "hidden")).isTrue();
        assertThat(columnExists("albums", "hidden")).isTrue();
        assertThat(jdbc.queryForObject("select success from flyway_schema_history where version = '11'", Boolean.class)).isTrue();

        final Binder binder = new Binder(new MapConfigurationPropertySource(Map.of("smegshots.hidden.unlock-duration", "15m")));
        assertThat(binder.bindOrCreate("smegshots", SmegshotsProperties.class).uploads()).isNotNull();
    }

    private boolean columnExists(final String table, final String column) {
        final Integer count = jdbc.queryForObject(
                "select count(*) from information_schema.columns where table_name = ? and column_name = ?",
                Integer.class, table, column);
        return count != null && count > 0;
    }

    private static void expectLegacyMe(final ResultActions result) throws Exception {
        result.andExpect(jsonPath("$.hiddenPinSet").value(false))
                .andExpect(jsonPath("$.hiddenUnlocked").value(true))
                .andExpect(jsonPath("$.hiddenUnlockedUntil").value(nullValue()))
                .andExpect(jsonPath("$.hiddenPinTag").value(nullValue()));
    }

    /** Authorized request that must answer 200 (never 403). */
    private ResultActions read(final MockHttpServletRequestBuilder request, final String token) throws Exception {
        return read(request, token, status().isOk());
    }

    private ResultActions read(
            final MockHttpServletRequestBuilder request,
            final String token,
            final ResultMatcher expected) throws Exception {
        return mockMvc.perform(request.header(HttpHeaders.AUTHORIZATION, "Bearer " + token)).andExpect(expected);
    }

    /** Authorized request with an optional JSON body. */
    private ResultActions perform(final MockHttpServletRequestBuilder request, final String token, final String json) throws Exception {
        final MockHttpServletRequestBuilder authorized = request.header(HttpHeaders.AUTHORIZATION, "Bearer " + token);
        return mockMvc.perform(json == null ? authorized : authorized.contentType(MediaType.APPLICATION_JSON).content(json));
    }

    private String createUser(final String admin, final String username) throws Exception {
        final MvcResult result = perform(post("/api/v1/admin/users"), admin,
                "{\"username\":\"" + username + "\",\"password\":\"password-123\",\"displayName\":\"H\",\"admin\":false}")
                .andExpect(status().isCreated()).andReturn();
        return JsonPath.read(result.getResponse().getContentAsString(), "$.id");
    }

    private String createAlbum(final String token, final String name) throws Exception {
        final MvcResult result = perform(post("/api/v1/albums"), token, "{\"name\":\"" + name + "\"}")
                .andExpect(status().isCreated()).andReturn();
        return JsonPath.read(result.getResponse().getContentAsString(), "$.id");
    }

    private String upload(final String token, final byte[] bytes, final String name) throws Exception {
        final String json = "{\"checksum\":\"" + TestImages.sha256(bytes) + "\",\"fileName\":\"" + name
                + "\",\"mimeType\":\"image/jpeg\",\"takenAt\":\"" + Instant.parse("2026-04-01T00:00:00Z") + "\"}";
        final MvcResult result = mockMvc.perform(multipart("/api/v1/assets")
                        .file(new MockMultipartFile("file", name, "image/jpeg", bytes))
                        .file(new MockMultipartFile("metadata", "", MediaType.APPLICATION_JSON_VALUE, TestImages.utf8(json)))
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + token))
                .andExpect(status().isCreated()).andReturn();
        return JsonPath.read(result.getResponse().getContentAsString(), "$.id");
    }

    private static String ids(final String... ids) {
        return "{\"ids\":[\"" + String.join("\",\"", ids) + "\"]}";
    }
}
