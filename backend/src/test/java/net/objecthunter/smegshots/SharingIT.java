package net.objecthunter.smegshots;

import java.awt.Color;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.UUID;

import com.jayway.jsonpath.JsonPath;
import net.objecthunter.smegshots.library.LibraryService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.containsInAnyOrder;
import static org.hamcrest.Matchers.everyItem;
import static org.hamcrest.Matchers.hasItem;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.is;
import static org.hamcrest.Matchers.not;
import static org.hamcrest.Matchers.nullValue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class SharingIT extends IntegrationTestBase {

    private record Account(String id, String username, String token) {
    }

    @Autowired
    private LibraryService libraryService;

    @Test
    void ownerGrantsAndRevokesPartnerChoosesTimelineAndLeaves() throws Exception {
        final String admin = loginAsAdmin();
        final Account owner = account(admin, "own", "Olivia");
        final Account partner = account(admin, "par", "Paul");
        final Account other = account(admin, "oth", "Otto");

        // Directory: every user except the caller, sorted by username, for non-admins too.
        mockMvc.perform(as(get("/api/v1/users"), owner))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[*].id", hasItem(partner.id())))
                .andExpect(jsonPath("$[*].id", not(hasItem(owner.id()))))
                .andExpect(jsonPath("$[?(@.id == '" + partner.id() + "')].displayName").value(contains("Paul")))
                .andExpect(jsonPath("$[0].admin").doesNotExist());

        mockMvc.perform(as(put("/api/v1/sharing/partners/{id}", owner.id()), owner)).andExpect(status().isBadRequest());
        mockMvc.perform(as(put("/api/v1/sharing/partners/{id}", UUID.randomUUID()), owner)).andExpect(status().isNotFound());
        mockMvc.perform(as(put("/api/v1/sharing/partners/{id}", partner.id()), owner))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.partner.id").value(partner.id()))
                .andExpect(jsonPath("$.partner.username").value(partner.username()))
                .andExpect(jsonPath("$.createdAt").isNotEmpty());
        mockMvc.perform(as(put("/api/v1/sharing/partners/{id}", partner.id()), owner)).andExpect(status().isOk());
        mockMvc.perform(as(get("/api/v1/sharing/partners"), owner))
                .andExpect(jsonPath("$", hasSize(1)))
                .andExpect(jsonPath("$[0].partner.displayName").value("Paul"));
        mockMvc.perform(as(get("/api/v1/sharing/partners"), partner)).andExpect(jsonPath("$", hasSize(0)));

        mockMvc.perform(as(get("/api/v1/sharing/incoming"), partner))
                .andExpect(jsonPath("$", hasSize(1)))
                .andExpect(jsonPath("$[0].owner.id").value(owner.id()))
                .andExpect(jsonPath("$[0].showInTimeline").value(false));
        mockMvc.perform(as(put("/api/v1/sharing/incoming/{id}", owner.id()), partner)
                        .contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isBadRequest());
        mockMvc.perform(as(put("/api/v1/sharing/incoming/{id}", other.id()), partner)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"showInTimeline\":true}"))
                .andExpect(status().isNotFound());
        mockMvc.perform(as(put("/api/v1/sharing/incoming/{id}", owner.id()), partner)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"showInTimeline\":true}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.owner.username").value(owner.username()))
                .andExpect(jsonPath("$.showInTimeline").value(true));
        mockMvc.perform(as(get("/api/v1/sharing/incoming"), partner)).andExpect(jsonPath("$[0].showInTimeline").value(true));
        mockMvc.perform(as(get("/api/v1/shared/{id}/assets", owner.id()), partner)).andExpect(status().isOk());

        // The partner leaves (idempotent); the owner's list is empty again.
        mockMvc.perform(as(delete("/api/v1/sharing/incoming/{id}", owner.id()), partner)).andExpect(status().isNoContent());
        mockMvc.perform(as(delete("/api/v1/sharing/incoming/{id}", owner.id()), partner)).andExpect(status().isNoContent());
        mockMvc.perform(as(get("/api/v1/sharing/incoming"), partner)).andExpect(jsonPath("$", hasSize(0)));
        mockMvc.perform(as(get("/api/v1/sharing/partners"), owner)).andExpect(jsonPath("$", hasSize(0)));
        mockMvc.perform(as(get("/api/v1/shared/{id}/assets", owner.id()), partner)).andExpect(status().isNotFound());

        // The owner grants again and revokes (idempotent).
        mockMvc.perform(as(put("/api/v1/sharing/partners/{id}", partner.id()), owner)).andExpect(status().isCreated());
        mockMvc.perform(as(get("/api/v1/sharing/incoming"), partner)).andExpect(jsonPath("$[0].showInTimeline").value(false));
        mockMvc.perform(as(delete("/api/v1/sharing/partners/{id}", partner.id()), owner)).andExpect(status().isNoContent());
        mockMvc.perform(as(delete("/api/v1/sharing/partners/{id}", partner.id()), owner)).andExpect(status().isNoContent());
        mockMvc.perform(as(get("/api/v1/shared/{id}/albums", owner.id()), partner)).andExpect(status().isNotFound());
        mockMvc.perform(as(get("/api/v1/shared/{id}/changes", owner.id()), partner)).andExpect(status().isNotFound());
        mockMvc.perform(as(get("/api/v1/shared/{id}/assets/days", owner.id()), partner)).andExpect(status().isNotFound());
    }

    @Test
    void partnerReadsVisibleAssetsAndAlbumsButCannotChangeAnything() throws Exception {
        final String admin = loginAsAdmin();
        final Account owner = account(admin, "own", "Olivia");
        final Account partner = account(admin, "par", "Paul");
        final Account stranger = account(admin, "str", "Stan");
        final String visible = upload(owner, "visible.jpg", "2026-03-01T10:00:00Z", 1);
        final String hidden = upload(owner, "hidden.jpg", "2026-03-02T10:00:00Z", 2);
        final String inSecret = upload(owner, "in-secret.jpg", "2026-03-03T10:00:00Z", 3);
        final String trashed = upload(owner, "trashed.jpg", "2026-03-04T10:00:00Z", 4);
        final String deleted = upload(owner, "deleted.jpg", "2026-03-05T10:00:00Z", 5);
        final String cover = upload(owner, "cover.jpg", "2026-03-06T10:00:00Z", 6);
        ownerPost(owner, "/api/v1/assets/hide", ids(hidden));
        ownerPost(owner, "/api/v1/assets/trash", ids(trashed, deleted));
        mockMvc.perform(as(post("/api/v1/assets/delete"), owner).contentType(MediaType.APPLICATION_JSON).content(ids(deleted)))
                .andExpect(status().isNoContent());
        final String trip = createAlbum(owner, "Trip");
        ownerPost(owner, "/api/v1/albums/" + trip + "/assets", ids(visible, cover, hidden));
        mockMvc.perform(as(put("/api/v1/albums/{id}", trip), owner).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"Trip\",\"coverAssetId\":\"" + cover + "\"}"))
                .andExpect(status().isOk());
        // Members first, then hide the album: the members themselves stay unhidden.
        final String secret = createAlbum(owner, "Secret");
        ownerPost(owner, "/api/v1/albums/" + secret + "/assets", ids(inSecret));
        ownerPost(owner, "/api/v1/albums/" + secret + "/hide", null);
        grant(owner, partner);

        mockMvc.perform(as(get("/api/v1/assets/{id}", visible), partner))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.ownerId").value(owner.id()))
                .andExpect(jsonPath("$.ownerName").value("Olivia"))
                .andExpect(jsonPath("$.shared").value(true))
                .andExpect(jsonPath("$.deletable").value(false))
                .andExpect(jsonPath("$.deviceId").value(nullValue()))
                .andExpect(jsonPath("$.deviceAssetId").value(nullValue()));
        mockMvc.perform(as(get("/api/v1/assets/{id}", visible), owner))
                .andExpect(jsonPath("$.ownerId").value(owner.id()))
                .andExpect(jsonPath("$.ownerName").value(nullValue()))
                .andExpect(jsonPath("$.shared").value(false))
                .andExpect(jsonPath("$.deletable").value(true))
                .andExpect(jsonPath("$.deviceId").value("phone"));
        mockMvc.perform(as(get("/api/v1/assets/{id}/original", visible), partner).header(HttpHeaders.RANGE, "bytes=0-9"))
                .andExpect(status().isPartialContent())
                .andExpect(header().string(HttpHeaders.CONTENT_LENGTH, "10"));
        mockMvc.perform(as(get("/api/v1/assets/{id}/original", visible), partner)).andExpect(status().isOk());
        mockMvc.perform(as(get("/api/v1/assets/{id}/preview", visible), partner)).andExpect(status().isOk());
        mockMvc.perform(as(get("/api/v1/assets/{id}/thumbnail", visible), partner)).andExpect(status().isOk());
        mockMvc.perform(as(get("/api/v1/assets/{id}/tv", visible), partner)).andExpect(status().isOk());

        // Nobody else gets anything.
        mockMvc.perform(as(get("/api/v1/assets/{id}", visible), stranger)).andExpect(status().isNotFound());
        mockMvc.perform(as(get("/api/v1/assets/{id}/thumbnail", visible), stranger)).andExpect(status().isNotFound());
        mockMvc.perform(as(get("/api/v1/assets/{id}/original", visible), stranger)).andExpect(status().isNotFound());

        // Hidden, trashed and deleted assets are not shared.
        for (final String id : List.of(hidden, trashed, deleted, inSecret)) {
            mockMvc.perform(as(get("/api/v1/assets/{id}", id), partner)).andExpect(status().isNotFound());
            mockMvc.perform(as(get("/api/v1/assets/{id}/thumbnail", id), partner)).andExpect(status().isNotFound());
        }
        mockMvc.perform(as(get("/api/v1/shared/{id}/assets", owner.id()), partner))
                .andExpect(jsonPath("$.items[*].id", containsInAnyOrder(visible, cover)));

        // Asset mutations silently ignore the partner's ids.
        partnerPostEmpty(partner, "/api/v1/assets/trash", ids(visible));
        partnerPostEmpty(partner, "/api/v1/assets/hide", ids(visible));
        partnerPostEmpty(partner, "/api/v1/assets/unhide", ids(visible));
        partnerPostEmpty(partner, "/api/v1/assets/restore", ids(visible));
        mockMvc.perform(as(post("/api/v1/assets/rating"), partner).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"ids\":[\"" + visible + "\"],\"rating\":3}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(0)));
        mockMvc.perform(as(post("/api/v1/assets/delete"), partner).contentType(MediaType.APPLICATION_JSON).content(ids(visible)))
                .andExpect(status().isNoContent());
        mockMvc.perform(as(get("/api/v1/assets/{id}", visible), owner))
                .andExpect(jsonPath("$.status").value("ACTIVE"))
                .andExpect(jsonPath("$.hidden").value(false))
                .andExpect(jsonPath("$.rating").value(0));
        // Partners cannot put the owner's assets into their own albums either.
        final String mine = createAlbum(partner, "Mine");
        mockMvc.perform(as(post("/api/v1/albums/{id}/assets", mine), partner).contentType(MediaType.APPLICATION_JSON).content(ids(visible)))
                .andExpect(jsonPath("$.assetCount").value(0));
        mockMvc.perform(as(get("/api/v1/assets/{id}/albums", visible), partner)).andExpect(jsonPath("$", hasSize(0)));

        // Albums: readable, counts and cover as the partner sees them; mutations are 404.
        ownerPost(owner, "/api/v1/assets/hide", ids(cover));
        mockMvc.perform(as(get("/api/v1/albums/{id}", trip), owner))
                .andExpect(jsonPath("$.coverAssetId").value(cover))
                .andExpect(jsonPath("$.shared").value(false));
        mockMvc.perform(as(get("/api/v1/albums/{id}", trip), partner))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.shared").value(true))
                .andExpect(jsonPath("$.ownerId").value(owner.id()))
                .andExpect(jsonPath("$.ownerName").value("Olivia"))
                .andExpect(jsonPath("$.assetCount").value(1))
                .andExpect(jsonPath("$.coverAssetId").value(visible));
        mockMvc.perform(as(get("/api/v1/albums/{id}/assets", trip), partner))
                .andExpect(jsonPath("$.items[*].id", contains(visible)))
                .andExpect(jsonPath("$.items[0].shared").value(true))
                .andExpect(jsonPath("$.items[0].ownerName").value("Olivia"));
        mockMvc.perform(as(get("/api/v1/albums/{id}/asset-ids", trip), partner)).andExpect(jsonPath("$", contains(visible)));
        mockMvc.perform(as(get("/api/v1/albums/{id}", trip), stranger)).andExpect(status().isNotFound());
        mockMvc.perform(as(get("/api/v1/albums/{id}", secret), partner)).andExpect(status().isNotFound());
        mockMvc.perform(as(get("/api/v1/albums/{id}/assets", secret), partner)).andExpect(status().isNotFound());
        mockMvc.perform(as(put("/api/v1/albums/{id}", trip), partner).contentType(MediaType.APPLICATION_JSON).content("{\"name\":\"Mine\"}"))
                .andExpect(status().isNotFound());
        mockMvc.perform(as(post("/api/v1/albums/{id}/assets", trip), partner).contentType(MediaType.APPLICATION_JSON).content(ids(visible)))
                .andExpect(status().isNotFound());
        mockMvc.perform(as(post("/api/v1/albums/{id}/assets/remove", trip), partner).contentType(MediaType.APPLICATION_JSON).content(ids(visible)))
                .andExpect(status().isNotFound());
        mockMvc.perform(as(post("/api/v1/albums/{id}/hide", trip), partner)).andExpect(status().isNotFound());
        mockMvc.perform(as(delete("/api/v1/albums/{id}", trip), partner)).andExpect(status().isNotFound());
        mockMvc.perform(as(get("/api/v1/shared/{id}/albums", owner.id()), partner))
                .andExpect(jsonPath("$[*].id", contains(trip)))
                .andExpect(jsonPath("$[0].shared").value(true));
        mockMvc.perform(as(get("/api/v1/shared/{id}/albums", owner.id()), stranger)).andExpect(status().isNotFound());

        // Unhiding the album reveals its members; its own listing follows.
        ownerPost(owner, "/api/v1/albums/" + secret + "/unhide", null);
        mockMvc.perform(as(get("/api/v1/assets/{id}", inSecret), partner)).andExpect(status().isOk());
        mockMvc.perform(as(get("/api/v1/shared/{id}/albums", owner.id()), partner)).andExpect(jsonPath("$", hasSize(2)));

        // Owner-only endpoints never see the owner's library.
        mockMvc.perform(as(get("/api/v1/sync/changes"), partner)).andExpect(jsonPath("$.items", hasSize(0)));
        final String checksum = JsonPath.read(mockMvc.perform(as(get("/api/v1/assets/{id}", visible), owner))
                .andReturn().getResponse().getContentAsString(), "$.checksum");
        mockMvc.perform(as(post("/api/v1/assets/check"), partner).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"checksums\":[\"" + checksum + "\"]}"))
                .andExpect(jsonPath("$.matches", hasSize(0)));
        mockMvc.perform(as(get("/api/v1/trash"), partner)).andExpect(jsonPath("$.items", hasSize(0)));
        mockMvc.perform(as(get("/api/v1/me/stats"), partner)).andExpect(jsonPath("$.photos").value(0));
    }

    @Test
    void sharedTimelinePagesDaysRatingsAndMergedTimeline() throws Exception {
        final String admin = loginAsAdmin();
        final Account owner = account(admin, "own", "Olivia");
        final Account partner = account(admin, "par", "Paul");
        final Account stranger = account(admin, "str", "Stan");
        upload(owner, "o1.jpg", "2026-02-01T11:00:00Z", 11);
        final String o3 = upload(owner, "o3.jpg", "2026-02-03T11:00:00Z", 13);
        upload(owner, "o5.jpg", "2026-02-05T11:00:00Z", 15);
        final String oHidden = upload(owner, "o-hidden.jpg", "2026-02-06T11:00:00Z", 16);
        upload(partner, "p2.jpg", "2026-02-02T11:00:00Z", 12);
        upload(partner, "p4.jpg", "2026-02-04T11:00:00Z", 14);
        ownerPost(owner, "/api/v1/assets/hide", ids(oHidden));
        mockMvc.perform(as(post("/api/v1/assets/rating"), owner).contentType(MediaType.APPLICATION_JSON)
                .content("{\"ids\":[\"" + o3 + "\"],\"rating\":3}")).andExpect(status().isOk());
        grant(owner, partner);

        // One partner's library.
        final MvcResult first = mockMvc.perform(as(get("/api/v1/shared/{id}/assets", owner.id()), partner).param("limit", "2"))
                .andExpect(jsonPath("$.items[*].fileName", contains("o5.jpg", "o3.jpg")))
                .andExpect(jsonPath("$.items[*].shared", everyItem(is(true))))
                .andExpect(jsonPath("$.items[*].ownerName", everyItem(is("Olivia"))))
                .andExpect(jsonPath("$.nextCursor").isNotEmpty())
                .andReturn();
        final String next = JsonPath.read(first.getResponse().getContentAsString(), "$.nextCursor");
        mockMvc.perform(as(get("/api/v1/shared/{id}/assets", owner.id()), partner).param("cursor", next))
                .andExpect(jsonPath("$.items[*].fileName", contains("o1.jpg")))
                .andExpect(jsonPath("$.nextCursor").value(nullValue()));
        final MvcResult jump = mockMvc.perform(as(get("/api/v1/shared/{id}/assets", owner.id()), partner).param("day", "2026-02-04"))
                .andExpect(jsonPath("$.items[*].fileName", contains("o3.jpg", "o1.jpg")))
                .andExpect(jsonPath("$.prevCursor").isNotEmpty())
                .andReturn();
        final String prev = JsonPath.read(jump.getResponse().getContentAsString(), "$.prevCursor");
        mockMvc.perform(as(get("/api/v1/shared/{id}/assets", owner.id()), partner).param("newerThan", prev))
                .andExpect(jsonPath("$.items[*].fileName", contains("o5.jpg")));
        mockMvc.perform(as(get("/api/v1/shared/{id}/assets", owner.id()), partner).param("rating", "3"))
                .andExpect(jsonPath("$.items[*].id", contains(o3)))
                .andExpect(jsonPath("$.items[0].rating").value(3));
        mockMvc.perform(as(get("/api/v1/shared/{id}/assets/days", owner.id()), partner))
                .andExpect(jsonPath("$[*].day", contains("2026-02-05", "2026-02-03", "2026-02-01")));
        mockMvc.perform(as(get("/api/v1/shared/{id}/assets/days", owner.id()), partner).param("rating", "unrated"))
                .andExpect(jsonPath("$[*].day", contains("2026-02-05", "2026-02-01")));
        mockMvc.perform(as(get("/api/v1/shared/{id}/assets", owner.id()), stranger)).andExpect(status().isNotFound());
        mockMvc.perform(as(get("/api/v1/shared/{id}/assets/days", owner.id()), stranger)).andExpect(status().isNotFound());
        mockMvc.perform(as(get("/api/v1/shared/{id}/assets", partner.id()), partner)).andExpect(status().isNotFound());

        // The partner's own timeline stays their own until they opt in.
        mockMvc.perform(as(get("/api/v1/assets"), partner)).andExpect(jsonPath("$.items[*].fileName", contains("p4.jpg", "p2.jpg")));
        mockMvc.perform(as(put("/api/v1/sharing/incoming/{id}", owner.id()), partner)
                .contentType(MediaType.APPLICATION_JSON).content("{\"showInTimeline\":true}")).andExpect(status().isOk());
        mockMvc.perform(as(get("/api/v1/assets"), partner))
                .andExpect(jsonPath("$.items[*].fileName", contains("o5.jpg", "p4.jpg", "o3.jpg", "p2.jpg", "o1.jpg")))
                .andExpect(jsonPath("$.items[0].shared").value(true))
                .andExpect(jsonPath("$.items[0].ownerName").value("Olivia"))
                .andExpect(jsonPath("$.items[1].shared").value(false))
                .andExpect(jsonPath("$.items[1].ownerName").value(nullValue()));
        mockMvc.perform(as(get("/api/v1/assets"), partner).param("includeHidden", "true"))
                .andExpect(jsonPath("$.items", hasSize(5)));
        mockMvc.perform(as(get("/api/v1/assets"), partner).param("hidden", "true")).andExpect(jsonPath("$.items", hasSize(0)));
        mockMvc.perform(as(get("/api/v1/assets/days"), partner).param("hidden", "true")).andExpect(jsonPath("$", hasSize(0)));
        mockMvc.perform(as(get("/api/v1/assets"), partner).param("rating", "3")).andExpect(jsonPath("$.items[*].id", contains(o3)));
        mockMvc.perform(as(get("/api/v1/assets/days"), partner))
                .andExpect(jsonPath("$[*].day", contains("2026-02-05", "2026-02-04", "2026-02-03", "2026-02-02", "2026-02-01")));
        final MvcResult merged = mockMvc.perform(as(get("/api/v1/assets"), partner).param("limit", "2"))
                .andExpect(jsonPath("$.items[*].fileName", contains("o5.jpg", "p4.jpg"))).andReturn();
        final String mergedNext = JsonPath.read(merged.getResponse().getContentAsString(), "$.nextCursor");
        mockMvc.perform(as(get("/api/v1/assets"), partner).param("cursor", mergedNext))
                .andExpect(jsonPath("$.items[*].fileName", contains("o3.jpg", "p2.jpg", "o1.jpg")));
        mockMvc.perform(as(get("/api/v1/assets"), partner).param("day", "2026-02-03").param("limit", "1"))
                .andExpect(jsonPath("$.items[*].fileName", contains("o3.jpg")));
        // Merging is one-way: the owner's timeline does not include the partner.
        mockMvc.perform(as(get("/api/v1/assets"), owner)).andExpect(jsonPath("$.items", hasSize(3)));
    }

    @Test
    void partnerChangeFeedFollowsVisibility() throws Exception {
        final String admin = loginAsAdmin();
        final Account owner = account(admin, "own", "Olivia");
        final Account partner = account(admin, "par", "Paul");
        final String x = upload(owner, "x.jpg", "2026-01-01T10:00:00Z", 21);
        final String y = upload(owner, "y.jpg", "2026-01-02T10:00:00Z", 22);
        final String gone = upload(owner, "gone.jpg", "2026-01-03T10:00:00Z", 23);
        final String member = upload(owner, "member.jpg", "2026-01-04T10:00:00Z", 24);
        ownerPost(owner, "/api/v1/assets/hide", ids(gone));
        final String album = createAlbum(owner, "Album");
        ownerPost(owner, "/api/v1/albums/" + album + "/assets", ids(member));
        grant(owner, partner);

        // First download: only what the partner may see, no removals.
        final MvcResult initial = changes(owner, partner, null)
                .andExpect(jsonPath("$.items[*].id", containsInAnyOrder(x, y, member)))
                .andExpect(jsonPath("$.items[*].removed", everyItem(is(false))))
                .andExpect(jsonPath("$.items[0].asset.shared").value(true))
                .andExpect(jsonPath("$.items[0].asset.ownerName").value("Olivia"))
                .andExpect(jsonPath("$.nextCursor").isNotEmpty())
                .andReturn();
        String cursor = JsonPath.read(initial.getResponse().getContentAsString(), "$.nextCursor");
        changes(owner, partner, cursor)
                .andExpect(jsonPath("$.items", hasSize(0)))
                .andExpect(jsonPath("$.nextCursor").value(nullValue()));
        // Paged first download.
        changes(owner, partner, null, 1)
                .andExpect(jsonPath("$.items[*].id", contains(x)))
                .andExpect(jsonPath("$.nextCursor").isNotEmpty());

        // Hiding and rating.
        ownerPost(owner, "/api/v1/assets/hide", ids(y));
        mockMvc.perform(as(post("/api/v1/assets/rating"), owner).contentType(MediaType.APPLICATION_JSON)
                .content("{\"ids\":[\"" + x + "\"],\"rating\":2}")).andExpect(status().isOk());
        MvcResult page = changes(owner, partner, cursor)
                .andExpect(jsonPath("$.items[*].id", contains(y, x)))
                .andExpect(jsonPath("$.items[0].removed").value(true))
                .andExpect(jsonPath("$.items[0].asset").value(nullValue()))
                .andExpect(jsonPath("$.items[1].removed").value(false))
                .andExpect(jsonPath("$.items[1].asset.rating").value(2))
                .andReturn();
        cursor = JsonPath.read(page.getResponse().getContentAsString(), "$.nextCursor");

        // Trash and album hiding remove; unhiding the album brings members back.
        ownerPost(owner, "/api/v1/assets/trash", ids(x));
        ownerPost(owner, "/api/v1/albums/" + album + "/hide", null);
        page = changes(owner, partner, cursor)
                .andExpect(jsonPath("$.items[*].id", contains(x, member)))
                .andExpect(jsonPath("$.items[*].removed", everyItem(is(true))))
                .andReturn();
        cursor = JsonPath.read(page.getResponse().getContentAsString(), "$.nextCursor");
        mockMvc.perform(as(get("/api/v1/assets/{id}", member), owner)).andExpect(jsonPath("$.hidden").value(false));
        ownerPost(owner, "/api/v1/albums/" + album + "/unhide", null);
        page = changes(owner, partner, cursor)
                .andExpect(jsonPath("$.items[*].id", contains(member)))
                .andExpect(jsonPath("$.items[0].removed").value(false))
                .andReturn();
        cursor = JsonPath.read(page.getResponse().getContentAsString(), "$.nextCursor");

        // Removing a member from a hidden album makes it visible again; deleting a hidden album too.
        ownerPost(owner, "/api/v1/albums/" + album + "/hide", null);
        changes(owner, partner, cursor).andExpect(jsonPath("$.items[0].removed").value(true));
        ownerPost(owner, "/api/v1/albums/" + album + "/assets/remove", ids(member));
        changes(owner, partner, cursor)
                .andExpect(jsonPath("$.items[*].id", contains(member)))
                .andExpect(jsonPath("$.items[0].removed").value(false));
        ownerPost(owner, "/api/v1/albums/" + album + "/assets", ids(y));
        final MvcResult beforeDelete = changes(owner, partner, cursor).andReturn();
        cursor = JsonPath.read(beforeDelete.getResponse().getContentAsString(), "$.nextCursor");
        ownerPost(owner, "/api/v1/assets/unhide", ids(y));
        changes(owner, partner, cursor).andExpect(jsonPath("$.items[0].removed").value(true));
        mockMvc.perform(as(delete("/api/v1/albums/{id}", album), owner)).andExpect(status().isNoContent());
        changes(owner, partner, cursor)
                .andExpect(jsonPath("$.items[*].id", contains(y)))
                .andExpect(jsonPath("$.items[0].removed").value(false));

        // The owner's own sync feed is unchanged in shape; the partner's is empty.
        mockMvc.perform(as(get("/api/v1/sync/changes"), partner)).andExpect(jsonPath("$.items", hasSize(0)));
        mockMvc.perform(as(delete("/api/v1/sharing/partners/{id}", partner.id()), owner)).andExpect(status().isNoContent());
        changes(owner, partner, cursor).andExpect(status().isNotFound());
        mockMvc.perform(as(get("/api/v1/assets/{id}", y), partner)).andExpect(status().isNotFound());
    }

    @Test
    void externalLibraryAssetsAreShared() throws Exception {
        final String admin = loginAsAdmin();
        final Account owner = account(admin, "own", "Olivia");
        final Account partner = account(admin, "par", "Paul");
        final Path dir = Files.createTempDirectory("smegshots-shared-library-");
        Files.write(dir.resolve("lake.jpg"), TestImages.jpeg(64, 48, Color.BLUE));
        final MvcResult created = mockMvc.perform(post("/api/v1/admin/libraries").header(HttpHeaders.AUTHORIZATION, "Bearer " + admin)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"ownerId\":\"" + owner.id() + "\",\"name\":\"Archive\",\"path\":\"" + dir + "\"}"))
                .andExpect(status().isCreated()).andReturn();
        final UUID libraryId = UUID.fromString(JsonPath.read(created.getResponse().getContentAsString(), "$.id"));
        awaitIdle(libraryId);
        libraryService.scanNow(libraryId);
        grant(owner, partner);

        final MvcResult listed = mockMvc.perform(as(get("/api/v1/shared/{id}/assets", owner.id()), partner))
                .andExpect(jsonPath("$.items", hasSize(1)))
                .andExpect(jsonPath("$.items[0].source").value("EXTERNAL"))
                .andExpect(jsonPath("$.items[0].libraryId").value(nullValue()))
                .andExpect(jsonPath("$.items[0].deletable").value(false))
                .andReturn();
        final String id = JsonPath.read(listed.getResponse().getContentAsString(), "$.items[0].id");
        mockMvc.perform(as(get("/api/v1/assets/{id}/original", id), partner)).andExpect(status().isOk());
        mockMvc.perform(as(get("/api/v1/assets/{id}/thumbnail", id), partner)).andExpect(status().isOk());
    }

    // ---------------------------------------------------------------- helpers

    @Test
    void sharedAndMergedTimelinesFilterByMediaKind() throws Exception {
        final String admin = loginAsAdmin();
        final Account owner = account(admin, "kow", "Olga");
        final Account partner = account(admin, "kpa", "Pete");
        upload(owner, "o1.jpg", "2026-04-01T11:00:00Z", 21);
        final String o2 = uploadVideo(owner, "o2.mp4", "2026-04-02T11:00:00Z");
        final String o3 = upload(owner, "o3.jpg", "2026-04-03T11:00:00Z", 23);
        final String oHidden = uploadVideo(owner, "o-hidden.mp4", "2026-04-04T11:00:00Z");
        final String p2 = uploadVideo(partner, "p2.mp4", "2026-04-02T15:00:00Z");
        upload(partner, "p5.jpg", "2026-04-05T11:00:00Z", 25);
        ownerPost(owner, "/api/v1/assets/hide", ids(oHidden));
        ownerPost(owner, "/api/v1/assets/rating", "{\"ids\":[\"" + o2 + "\",\"" + o3 + "\"],\"rating\":3}");
        grant(owner, partner);

        // One partner's library.
        mockMvc.perform(as(get("/api/v1/shared/{id}/assets", owner.id()), partner).param("kind", "video"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items[*].id", contains(o2)));
        mockMvc.perform(as(get("/api/v1/shared/{id}/assets", owner.id()), partner).param("kind", "Photo").param("rating", "3"))
                .andExpect(jsonPath("$.items[*].id", contains(o3)));
        mockMvc.perform(as(get("/api/v1/shared/{id}/assets", owner.id()), partner).param("kind", "photo").param("day", "2026-04-02"))
                .andExpect(jsonPath("$.items[*].fileName", contains("o1.jpg")))
                .andExpect(jsonPath("$.prevCursor").isNotEmpty());
        mockMvc.perform(as(get("/api/v1/shared/{id}/assets/days", owner.id()), partner).param("kind", "photo"))
                .andExpect(jsonPath("$[*].day", contains("2026-04-03", "2026-04-01")));
        mockMvc.perform(as(get("/api/v1/shared/{id}/assets/days", owner.id()), partner).param("kind", "video"))
                .andExpect(jsonPath("$[*].day", contains("2026-04-02")));
        mockMvc.perform(as(get("/api/v1/shared/{id}/assets", owner.id()), partner).param("kind", "audio"))
                .andExpect(status().isBadRequest());
        mockMvc.perform(as(get("/api/v1/shared/{id}/assets/days", owner.id()), partner).param("kind", "audio"))
                .andExpect(status().isBadRequest());

        // Merged rows obey the filter too.
        mockMvc.perform(as(put("/api/v1/sharing/incoming/{id}", owner.id()), partner)
                .contentType(MediaType.APPLICATION_JSON).content("{\"showInTimeline\":true}")).andExpect(status().isOk());
        mockMvc.perform(as(get("/api/v1/assets"), partner).param("kind", "video"))
                .andExpect(jsonPath("$.items[*].id", contains(p2, o2)));
        mockMvc.perform(as(get("/api/v1/assets"), partner).param("kind", "photo"))
                .andExpect(jsonPath("$.items[*].fileName", contains("p5.jpg", "o3.jpg", "o1.jpg")));
        mockMvc.perform(as(get("/api/v1/assets"), partner).param("kind", "video").param("rating", "3"))
                .andExpect(jsonPath("$.items[*].id", contains(o2)));
        mockMvc.perform(as(get("/api/v1/assets"), partner).param("kind", "video").param("includeHidden", "true"))
                .andExpect(jsonPath("$.items[*].id", contains(p2, o2)));
        mockMvc.perform(as(get("/api/v1/assets/days"), partner).param("kind", "video"))
                .andExpect(jsonPath("$[*].day", contains("2026-04-02")))
                .andExpect(jsonPath("$[0].count").value(2));
    }

    private org.springframework.test.web.servlet.ResultActions changes(final Account owner, final Account partner, final String cursor)
            throws Exception {
        return changes(owner, partner, cursor, 500);
    }

    private org.springframework.test.web.servlet.ResultActions changes(
            final Account owner, final Account partner, final String cursor, final int limit) throws Exception {
        final MockHttpServletRequestBuilder request = as(get("/api/v1/shared/{id}/changes", owner.id()), partner)
                .param("limit", String.valueOf(limit));
        if (cursor != null) {
            request.param("cursor", cursor);
        }
        return mockMvc.perform(request);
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

    private Account account(final String admin, final String prefix, final String displayName) throws Exception {
        final String username = prefix + UUID.randomUUID().toString().substring(0, 8);
        final MvcResult result = mockMvc.perform(post("/api/v1/admin/users").header(HttpHeaders.AUTHORIZATION, "Bearer " + admin)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"username\":\"" + username + "\",\"password\":\"password-123\",\"displayName\":\""
                                + displayName + "\",\"admin\":false}"))
                .andExpect(status().isCreated()).andReturn();
        final String id = JsonPath.read(result.getResponse().getContentAsString(), "$.id");
        return new Account(id, username, login(username, "password-123"));
    }

    private void grant(final Account owner, final Account partner) throws Exception {
        mockMvc.perform(as(put("/api/v1/sharing/partners/{id}", partner.id()), owner)).andExpect(status().isCreated());
    }

    private static MockHttpServletRequestBuilder as(final MockHttpServletRequestBuilder request, final Account account) {
        return request.header(HttpHeaders.AUTHORIZATION, "Bearer " + account.token());
    }

    private void ownerPost(final Account owner, final String path, final String body) throws Exception {
        final MockHttpServletRequestBuilder request = as(post(path), owner);
        if (body != null) {
            request.contentType(MediaType.APPLICATION_JSON).content(body);
        }
        mockMvc.perform(request).andExpect(status().isOk());
    }

    private void partnerPostEmpty(final Account partner, final String path, final String body) throws Exception {
        mockMvc.perform(as(post(path), partner).contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(0)));
    }

    private String createAlbum(final Account account, final String name) throws Exception {
        final MvcResult result = mockMvc.perform(as(post("/api/v1/albums"), account)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"name\":\"" + name + "\"}"))
                .andExpect(status().isCreated()).andReturn();
        return JsonPath.read(result.getResponse().getContentAsString(), "$.id");
    }

    private String uploadVideo(final Account account, final String name, final String takenAt) throws Exception {
        final byte[] bytes = TestImages.utf8("fake shared video " + name + " " + UUID.randomUUID());
        final String json = "{\"checksum\":\"" + TestImages.sha256(bytes) + "\",\"fileName\":\"" + name
                + "\",\"mimeType\":\"video/mp4\",\"takenAt\":\"" + takenAt + "\",\"timeZone\":\"Europe/Berlin\"}";
        final MvcResult result = mockMvc.perform(multipart("/api/v1/assets")
                        .file(new MockMultipartFile("file", name, "video/mp4", bytes))
                        .file(new MockMultipartFile("metadata", "", MediaType.APPLICATION_JSON_VALUE, TestImages.utf8(json)))
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + account.token()))
                .andExpect(status().isCreated()).andReturn();
        return JsonPath.read(result.getResponse().getContentAsString(), "$.id");
    }

    private String upload(final Account account, final String name, final String takenAt, final int seed) throws Exception {
        final byte[] bytes = TestImages.jpeg(30 + seed, 20, new Color((seed * 37) % 256, (seed * 11) % 256, 90));
        final String json = "{\"checksum\":\"" + TestImages.sha256(bytes) + "\",\"fileName\":\"" + name
                + "\",\"mimeType\":\"image/jpeg\",\"takenAt\":\"" + takenAt + "\",\"timeZone\":\"Europe/Berlin\""
                + ",\"deviceId\":\"phone\",\"deviceAssetId\":\"" + seed + "\"}";
        final MvcResult result = mockMvc.perform(multipart("/api/v1/assets")
                        .file(new MockMultipartFile("file", name, "image/jpeg", bytes))
                        .file(new MockMultipartFile("metadata", "", MediaType.APPLICATION_JSON_VALUE, TestImages.utf8(json)))
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + account.token()))
                .andExpect(status().isCreated()).andReturn();
        return JsonPath.read(result.getResponse().getContentAsString(), "$.id");
    }

    private static String ids(final String... ids) {
        return "{\"ids\":[\"" + String.join("\",\"", ids) + "\"]}";
    }
}
