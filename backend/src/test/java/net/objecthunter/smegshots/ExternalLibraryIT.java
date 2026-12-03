package net.objecthunter.smegshots;

import java.awt.Color;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.UUID;

import com.jayway.jsonpath.JsonPath;
import net.objecthunter.smegshots.asset.AssetService;
import net.objecthunter.smegshots.library.LibraryScanner;
import net.objecthunter.smegshots.library.LibraryService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.web.servlet.MvcResult;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.everyItem;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.is;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class ExternalLibraryIT extends IntegrationTestBase {

    @Autowired
    private LibraryService libraryService;

    @Autowired
    private AssetService assetService;

    @Autowired
    private JdbcTemplate jdbc;

    @Test
    void indexesReadOnlyDirectoryAndNeverDeletesItsFiles() throws Exception {
        final String admin = loginAsAdmin();
        final String username = "lib" + UUID.randomUUID().toString().substring(0, 8);
        final String userId = createUser(admin, username);
        final String user = login(username, "password-123");

        final Path dir = Files.createTempDirectory("smegshots-library-");
        Files.createDirectories(dir.resolve("2024/holiday"));
        final byte[] first = TestImages.jpeg(300, 200, Color.CYAN);
        final byte[] second = TestImages.jpeg(200, 300, Color.MAGENTA);
        Files.write(dir.resolve("2024/holiday/beach.jpg"), first);
        Files.write(dir.resolve("2024/holiday/.hidden.jpg"), first);
        Files.write(dir.resolve("notes.txt"), TestImages.utf8("ignored"));
        Files.write(dir.resolve("mountain.JPG"), second);

        mockMvc.perform(post("/api/v1/admin/libraries").header(HttpHeaders.AUTHORIZATION, "Bearer " + user)
                        .contentType(MediaType.APPLICATION_JSON).content(libraryJson(userId, dir)))
                .andExpect(status().isForbidden());
        mockMvc.perform(post("/api/v1/admin/libraries").header(HttpHeaders.AUTHORIZATION, "Bearer " + admin)
                        .contentType(MediaType.APPLICATION_JSON).content(libraryJson(userId, dir.resolve("missing"))))
                .andExpect(status().isBadRequest());
        final MvcResult created = mockMvc.perform(post("/api/v1/admin/libraries").header(HttpHeaders.AUTHORIZATION, "Bearer " + admin)
                        .contentType(MediaType.APPLICATION_JSON).content(libraryJson(userId, dir)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.ownerUsername").value(username))
                .andReturn();
        final UUID libraryId = UUID.fromString(JsonPath.read(created.getResponse().getContentAsString(), "$.id"));
        mockMvc.perform(post("/api/v1/admin/libraries").header(HttpHeaders.AUTHORIZATION, "Bearer " + admin)
                        .contentType(MediaType.APPLICATION_JSON).content(libraryJson(userId, dir.resolve("2024"))))
                .andExpect(status().isConflict());

        awaitIdle(libraryId);
        LibraryScanner.Result result = libraryService.scanNow(libraryId);
        assertThat(result.files()).isEqualTo(2);

        mockMvc.perform(get("/api/v1/me/stats").header(HttpHeaders.AUTHORIZATION, "Bearer " + user))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.photos").value(2))
                .andExpect(jsonPath("$.videos").value(0))
                .andExpect(jsonPath("$.uploadedBytes").value(0))
                .andExpect(jsonPath("$.externalBytes").value(first.length + second.length))
                .andExpect(jsonPath("$.storageTotalBytes").value(org.hamcrest.Matchers.greaterThan(0L)))
                .andExpect(jsonPath("$.libraries", hasSize(1)))
                .andExpect(jsonPath("$.libraries[0].fileCount").value(2))
                .andExpect(jsonPath("$.server.addresses").isArray())
                .andExpect(jsonPath("$.server.port").value(0));
        mockMvc.perform(get("/api/v1/assets").header(HttpHeaders.AUTHORIZATION, "Bearer " + user))
                .andExpect(jsonPath("$.items", hasSize(2)))
                .andExpect(jsonPath("$.items[*].source").value(everyItem(is("EXTERNAL"))))
                .andExpect(jsonPath("$.items[*].deletable").value(everyItem(is(false))));
        final MvcResult page = mockMvc.perform(get("/api/v1/assets").header(HttpHeaders.AUTHORIZATION, "Bearer " + user)).andReturn();
        final String assetId = JsonPath.read(page.getResponse().getContentAsString(), "$.items[0].id");

        mockMvc.perform(get("/api/v1/assets/{id}/thumbnail", assetId).header(HttpHeaders.AUTHORIZATION, "Bearer " + user))
                .andExpect(status().isOk());
        mockMvc.perform(get("/api/v1/assets/{id}/original", assetId).header(HttpHeaders.AUTHORIZATION, "Bearer " + user))
                .andExpect(status().isOk());

        mockMvc.perform(post("/api/v1/assets/trash").header(HttpHeaders.AUTHORIZATION, "Bearer " + user)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"ids\":[\"" + assetId + "\"]}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].status").value("TRASHED"))
                .andExpect(jsonPath("$[0].deletable").value(false));
        // The trash only hides a library file: neither deleting it for good nor emptying the trash removes anything.
        mockMvc.perform(post("/api/v1/assets/delete").header(HttpHeaders.AUTHORIZATION, "Bearer " + user)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"ids\":[\"" + assetId + "\"]}"))
                .andExpect(status().isNoContent());
        mockMvc.perform(delete("/api/v1/trash").header(HttpHeaders.AUTHORIZATION, "Bearer " + user))
                .andExpect(status().isNoContent());
        mockMvc.perform(get("/api/v1/trash").header(HttpHeaders.AUTHORIZATION, "Bearer " + user))
                .andExpect(jsonPath("$.items[*].id", contains(assetId)))
                .andExpect(jsonPath("$.items[0].deletable").value(false));
        mockMvc.perform(get("/api/v1/assets").header(HttpHeaders.AUTHORIZATION, "Bearer " + user))
                .andExpect(jsonPath("$.items", hasSize(1)));
        mockMvc.perform(get("/api/v1/assets/{id}/thumbnail", assetId).header(HttpHeaders.AUTHORIZATION, "Bearer " + user))
                .andExpect(status().isOk());
        assertThat(dir.resolve("mountain.JPG")).exists();
        assertThat(dir.resolve("2024/holiday/beach.jpg")).exists();
        mockMvc.perform(post("/api/v1/assets/restore").header(HttpHeaders.AUTHORIZATION, "Bearer " + user)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"ids\":[\"" + assetId + "\"]}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].status").value("ACTIVE"));
        mockMvc.perform(get("/api/v1/assets").header(HttpHeaders.AUTHORIZATION, "Bearer " + user))
                .andExpect(jsonPath("$.items", hasSize(2)));

        mockMvc.perform(multipart("/api/v1/assets")
                        .file(new MockMultipartFile("file", "copy.jpg", "image/jpeg", first))
                        .file(new MockMultipartFile("metadata", "", MediaType.APPLICATION_JSON_VALUE, TestImages.utf8(
                                "{\"checksum\":\"" + TestImages.sha256(first) + "\",\"fileName\":\"copy.jpg\",\"mimeType\":\"image/jpeg\"}")))
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + user))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.source").value("EXTERNAL"));

        Files.delete(dir.resolve("mountain.JPG"));
        result = libraryService.scanNow(libraryId);
        assertThat(result.removed()).isEqualTo(1);
        mockMvc.perform(get("/api/v1/assets").header(HttpHeaders.AUTHORIZATION, "Bearer " + user))
                .andExpect(jsonPath("$.items", hasSize(1)));
        mockMvc.perform(get("/api/v1/sync/changes").header(HttpHeaders.AUTHORIZATION, "Bearer " + user))
                .andExpect(jsonPath("$.items[?(@.status == 'DELETED')]", hasSize(1)));

        Files.write(dir.resolve("mountain-again.jpg"), second);
        result = libraryService.scanNow(libraryId);
        assertThat(result.indexed()).isEqualTo(1);
        mockMvc.perform(get("/api/v1/assets").header(HttpHeaders.AUTHORIZATION, "Bearer " + user))
                .andExpect(jsonPath("$.items", hasSize(2)))
                .andExpect(jsonPath("$.items[?(@.fileName == 'mountain.JPG')]", hasSize(1)));

        mockMvc.perform(delete("/api/v1/admin/libraries/{id}", libraryId).header(HttpHeaders.AUTHORIZATION, "Bearer " + admin))
                .andExpect(status().isNoContent());
        mockMvc.perform(get("/api/v1/assets").header(HttpHeaders.AUTHORIZATION, "Bearer " + user))
                .andExpect(jsonPath("$.items", hasSize(0)));
        assertThat(dir.resolve("2024/holiday/beach.jpg")).exists();
        mockMvc.perform(get("/api/v1/admin/libraries").header(HttpHeaders.AUTHORIZATION, "Bearer " + admin))
                .andExpect(jsonPath("$[?(@.id == '" + libraryId + "')]", hasSize(0)));
    }

    @Test
    void trashedLibraryFilesStayInTheTrashUntilTheFileIsGone() throws Exception {
        final String admin = loginAsAdmin();
        final String username = "lt" + UUID.randomUUID().toString().substring(0, 8);
        final String userId = createUser(admin, username);
        final String user = login(username, "password-123");

        final Path dir = Files.createTempDirectory("smegshots-library-trash-");
        Files.write(dir.resolve("keep.jpg"), TestImages.jpeg(60, 40, Color.GREEN));
        Files.write(dir.resolve("touched.jpg"), TestImages.jpeg(61, 40, Color.ORANGE));
        Files.write(dir.resolve("moved.jpg"), TestImages.jpeg(62, 40, Color.PINK));
        Files.write(dir.resolve("gone.jpg"), TestImages.jpeg(63, 40, Color.GRAY));
        final UUID libraryId = createLibrary(admin, userId, dir);

        final String listed = mockMvc.perform(get("/api/v1/assets").header(HttpHeaders.AUTHORIZATION, "Bearer " + user))
                .andReturn().getResponse().getContentAsString();
        final String touched = JsonPath.<java.util.List<String>>read(listed, "$.items[?(@.fileName == 'touched.jpg')].id").getFirst();
        final String moved = JsonPath.<java.util.List<String>>read(listed, "$.items[?(@.fileName == 'moved.jpg')].id").getFirst();
        final String gone = JsonPath.<java.util.List<String>>read(listed, "$.items[?(@.fileName == 'gone.jpg')].id").getFirst();
        mockMvc.perform(post("/api/v1/assets/trash").header(HttpHeaders.AUTHORIZATION, "Bearer " + user)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"ids\":[\"" + touched + "\",\"" + moved + "\",\"" + gone + "\"]}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[*].status").value(everyItem(is("TRASHED"))));

        // The retention never applies to library files: the purge job leaves them, however old.
        jdbc.update("update assets set trashed_at = trashed_at - interval '400 days' where owner_id = ?", UUID.fromString(userId));
        assertThat(assetService.purgeExpired()).isZero();
        mockMvc.perform(get("/api/v1/trash").header(HttpHeaders.AUTHORIZATION, "Bearer " + user))
                .andExpect(jsonPath("$.items", hasSize(3)));

        // A rescan keeps them trashed, also when a file was only touched or moved meanwhile.
        Files.setLastModifiedTime(dir.resolve("touched.jpg"), java.nio.file.attribute.FileTime.from(java.time.Instant.parse("2020-01-01T00:00:00Z")));
        Files.createDirectories(dir.resolve("sorted"));
        Files.move(dir.resolve("moved.jpg"), dir.resolve("sorted/renamed.jpg"));
        libraryService.scanNow(libraryId);
        mockMvc.perform(get("/api/v1/assets").header(HttpHeaders.AUTHORIZATION, "Bearer " + user))
                .andExpect(jsonPath("$.items[*].fileName", contains("keep.jpg")));
        mockMvc.perform(get("/api/v1/trash").header(HttpHeaders.AUTHORIZATION, "Bearer " + user))
                .andExpect(jsonPath("$.items[*].id", org.hamcrest.Matchers.containsInAnyOrder(touched, moved, gone)));
        mockMvc.perform(get("/api/v1/assets/{id}/thumbnail", touched).header(HttpHeaders.AUTHORIZATION, "Bearer " + user))
                .andExpect(status().isOk());

        // Deleting the file in the directory is what removes it for good: the next scan leaves a tombstone.
        Files.delete(dir.resolve("gone.jpg"));
        final LibraryScanner.Result result = libraryService.scanNow(libraryId);
        assertThat(result.removed()).isEqualTo(1);
        mockMvc.perform(get("/api/v1/trash").header(HttpHeaders.AUTHORIZATION, "Bearer " + user))
                .andExpect(jsonPath("$.items[*].id", org.hamcrest.Matchers.containsInAnyOrder(touched, moved)));
        mockMvc.perform(get("/api/v1/assets/{id}", gone).header(HttpHeaders.AUTHORIZATION, "Bearer " + user))
                .andExpect(status().isNotFound());

        // Restoring brings a file back to the timeline at its current place.
        mockMvc.perform(post("/api/v1/assets/restore").header(HttpHeaders.AUTHORIZATION, "Bearer " + user)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"ids\":[\"" + moved + "\"]}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].status").value("ACTIVE"));
        mockMvc.perform(get("/api/v1/assets/{id}/original", moved).header(HttpHeaders.AUTHORIZATION, "Bearer " + user))
                .andExpect(status().isOk());
    }

    @Test
    void rescanPicksUpRawFilesAddedLater() throws Exception {
        final String admin = loginAsAdmin();
        final String username = "raw" + UUID.randomUUID().toString().substring(0, 8);
        final String userId = createUser(admin, username);
        final String user = login(username, "password-123");
        final Path dir = Files.createTempDirectory("smegshots-raw-library-");
        Files.write(dir.resolve("first.jpg"), TestImages.jpeg(120, 80, Color.RED));
        final MvcResult created = mockMvc.perform(post("/api/v1/admin/libraries").header(HttpHeaders.AUTHORIZATION, "Bearer " + admin)
                        .contentType(MediaType.APPLICATION_JSON).content(libraryJson(userId, dir)))
                .andExpect(status().isCreated()).andReturn();
        final UUID libraryId = UUID.fromString(JsonPath.read(created.getResponse().getContentAsString(), "$.id"));
        awaitIdle(libraryId);
        libraryService.scanNow(libraryId);

        Files.createDirectories(dir.resolve("DCIM/100NIKON"));
        Files.write(dir.resolve("DCIM/100NIKON/DSC_0001.NEF"), TestRaw.nef(TestImages.jpeg(800, 600, Color.ORANGE), 1));
        Files.write(dir.resolve("DCIM/100NIKON/DSC_0002.nef"), TestRaw.nef(TestImages.jpeg(600, 800, Color.BLUE), 1));
        final LibraryScanner.Result result = libraryService.scanNow(libraryId);

        assertThat(result.files()).isEqualTo(3);
        assertThat(result.indexed()).isEqualTo(2);
        assertThat(result.failed()).isZero();
        mockMvc.perform(get("/api/v1/assets").header(HttpHeaders.AUTHORIZATION, "Bearer " + user))
                .andExpect(jsonPath("$.items", hasSize(3)))
                .andExpect(jsonPath("$.items[?(@.mimeType == 'image/x-nikon-nef')]", hasSize(2)))
                .andExpect(jsonPath("$.items[?(@.mimeType == 'image/x-nikon-nef')].hasThumbnail").value(everyItem(is(true))));
    }

    @Test
    void scanLogsErrorsAndDuplicatesPerFile() throws Exception {
        final String admin = loginAsAdmin();
        final String username = "log" + UUID.randomUUID().toString().substring(0, 8);
        final String userId = createUser(admin, username);
        final Path dir = Files.createTempDirectory("smegshots-issues-");
        final byte[] photo = TestImages.jpeg(90, 60, Color.YELLOW);
        Files.write(dir.resolve("a.jpg"), photo);
        Files.write(dir.resolve("copy-of-a.jpg"), photo);
        final Path locked = Files.write(dir.resolve("locked.jpg"), TestImages.jpeg(91, 60, Color.BLACK));
        Files.setPosixFilePermissions(locked, java.util.Set.of());
        try {
            final MvcResult created = mockMvc.perform(post("/api/v1/admin/libraries").header(HttpHeaders.AUTHORIZATION, "Bearer " + admin)
                            .contentType(MediaType.APPLICATION_JSON).content(libraryJson(userId, dir)))
                    .andExpect(status().isCreated()).andReturn();
            final UUID libraryId = UUID.fromString(JsonPath.read(created.getResponse().getContentAsString(), "$.id"));
            awaitIdle(libraryId);
            libraryService.scanNow(libraryId);

            mockMvc.perform(get("/api/v1/admin/libraries/{id}/issues", libraryId).header(HttpHeaders.AUTHORIZATION, "Bearer " + admin))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$", hasSize(2)))
                    .andExpect(jsonPath("$[0].kind").value("ERROR"))
                    .andExpect(jsonPath("$[0].path").value("locked.jpg"))
                    .andExpect(jsonPath("$[0].message").value(org.hamcrest.Matchers.startsWith("Permission denied")))
                    .andExpect(jsonPath("$[1].kind").value("DUPLICATE"))
                    .andExpect(jsonPath("$[1].message").value(org.hamcrest.Matchers.containsString("library file")));
            mockMvc.perform(get("/api/v1/admin/libraries").header(HttpHeaders.AUTHORIZATION, "Bearer " + admin))
                    .andExpect(jsonPath("$[?(@.id == '" + libraryId + "')].errorCount").value(org.hamcrest.Matchers.contains(1)))
                    .andExpect(jsonPath("$[?(@.id == '" + libraryId + "')].duplicateCount").value(org.hamcrest.Matchers.contains(1)));

            // The next scan replaces the log.
            Files.setPosixFilePermissions(locked, java.nio.file.attribute.PosixFilePermissions.fromString("rw-r--r--"));
            Files.delete(dir.resolve("copy-of-a.jpg"));
            libraryService.scanNow(libraryId);
            mockMvc.perform(get("/api/v1/admin/libraries/{id}/issues", libraryId).header(HttpHeaders.AUTHORIZATION, "Bearer " + admin))
                    .andExpect(jsonPath("$", hasSize(0)));
            mockMvc.perform(get("/api/v1/admin/libraries/{id}/issues", libraryId).header(HttpHeaders.AUTHORIZATION, "Bearer " + login(username, "password-123")))
                    .andExpect(status().isForbidden());
        } finally {
            Files.setPosixFilePermissions(locked, java.nio.file.attribute.PosixFilePermissions.fromString("rw-r--r--"));
        }
    }

    @Autowired
    private net.objecthunter.smegshots.asset.AssetRepository assetRepository;

    @Autowired
    private org.springframework.transaction.support.TransactionTemplate transactions;

    @Test
    void rescanRetriesMissingPreviewsAndLogsTheReason() throws Exception {
        final String admin = loginAsAdmin();
        final String username = "pv" + UUID.randomUUID().toString().substring(0, 8);
        final String userId = createUser(admin, username);
        final String user = login(username, "password-123");
        final Path dir = Files.createTempDirectory("smegshots-previews-");
        Files.write(dir.resolve("good.jpg"), TestImages.jpeg(120, 90, Color.MAGENTA));
        Files.write(dir.resolve("broken.jpg"), TestImages.utf8("definitely not a jpeg"));
        final MvcResult created = mockMvc.perform(post("/api/v1/admin/libraries").header(HttpHeaders.AUTHORIZATION, "Bearer " + admin)
                        .contentType(MediaType.APPLICATION_JSON).content(libraryJson(userId, dir)))
                .andExpect(status().isCreated()).andReturn();
        final UUID libraryId = UUID.fromString(JsonPath.read(created.getResponse().getContentAsString(), "$.id"));
        awaitIdle(libraryId);
        libraryService.scanNow(libraryId);
        issues(admin, libraryId)
                .andExpect(jsonPath("$", hasSize(1)))
                .andExpect(jsonPath("$[0].kind").value("ERROR"))
                .andExpect(jsonPath("$[0].path").value("broken.jpg"))
                .andExpect(jsonPath("$[0].message").value(org.hamcrest.Matchers.endsWith("o preview: image format not supported by the server")));

        // Simulate a preview that went missing for an unchanged file; the rescan recreates it.
        final MvcResult page = mockMvc.perform(get("/api/v1/assets").header(HttpHeaders.AUTHORIZATION, "Bearer " + user)).andReturn();
        final String goodId = JsonPath.<java.util.List<String>>read(page.getResponse().getContentAsString(), "$.items[?(@.fileName == 'good.jpg')].id").getFirst();
        transactions.executeWithoutResult(status -> assetRepository.findById(UUID.fromString(goodId)).orElseThrow().markThumbnail(false));

        libraryService.scanNow(libraryId);
        issues(admin, libraryId)
                .andExpect(jsonPath("$", hasSize(1)))
                .andExpect(jsonPath("$[0].path").value("broken.jpg"))
                .andExpect(jsonPath("$[0].message").value(org.hamcrest.Matchers.startsWith("No preview: ")));
        mockMvc.perform(get("/api/v1/assets/{id}", goodId).header(HttpHeaders.AUTHORIZATION, "Bearer " + user))
                .andExpect(jsonPath("$.hasThumbnail").value(true));
        mockMvc.perform(get("/api/v1/assets/{id}/thumbnail", goodId).header(HttpHeaders.AUTHORIZATION, "Bearer " + user))
                .andExpect(status().isOk());
    }

    @Test
    void editsOfLibraryFilesLiveOnTheServerAndFollowTheFile() throws Exception {
        final String admin = loginAsAdmin();
        final String username = "ed" + UUID.randomUUID().toString().substring(0, 8);
        final String userId = createUser(admin, username);
        final String user = login(username, "password-123");
        final Path dir = Files.createTempDirectory("smegshots-edit-library-");
        final Path file = Files.write(dir.resolve("lake.jpg"), TestImages.jpeg(120, 80, Color.BLUE));
        final java.nio.file.attribute.FileTime modified = Files.getLastModifiedTime(file);
        final MvcResult created = mockMvc.perform(post("/api/v1/admin/libraries").header(HttpHeaders.AUTHORIZATION, "Bearer " + admin)
                        .contentType(MediaType.APPLICATION_JSON).content(libraryJson(userId, dir)))
                .andExpect(status().isCreated()).andReturn();
        final UUID libraryId = UUID.fromString(JsonPath.read(created.getResponse().getContentAsString(), "$.id"));
        awaitIdle(libraryId);
        libraryService.scanNow(libraryId);
        final MvcResult page = mockMvc.perform(get("/api/v1/assets").header(HttpHeaders.AUTHORIZATION, "Bearer " + user)).andReturn();
        final String id = JsonPath.read(page.getResponse().getContentAsString(), "$.items[0].id");
        final byte[] before = Files.readAllBytes(file);

        mockMvc.perform(multipart(org.springframework.http.HttpMethod.PUT, "/api/v1/assets/{id}/edit", id)
                        .file(new MockMultipartFile("recipe", "", MediaType.APPLICATION_JSON_VALUE, TestImages.utf8("{\"version\":1}")))
                        .file(new MockMultipartFile("image", "e.jpg", "image/jpeg", TestImages.jpeg(40, 90, Color.RED)))
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + user))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.edited").value(true));
        final Path edit = storageRoot().resolve("edits").resolve(userId).resolve(id + "-v1.jpg");
        assertThat(edit).exists();
        assertThat(Files.readAllBytes(file)).isEqualTo(before);
        assertThat(Files.getLastModifiedTime(file)).isEqualTo(modified);

        // Unchanged file: nothing happens.
        libraryService.scanNow(libraryId);
        mockMvc.perform(get("/api/v1/assets/{id}", id).header(HttpHeaders.AUTHORIZATION, "Bearer " + user))
                .andExpect(jsonPath("$.status").value("ACTIVE"))
                .andExpect(jsonPath("$.edited").value(true))
                .andExpect(jsonPath("$.contentVersion").value(1));
        assertThat(edit).exists();

        // Moved: same asset, edit kept, derivatives from the edit.
        Files.createDirectories(dir.resolve("moved"));
        final Path moved = Files.move(file, dir.resolve("moved/lake.jpg"));
        transactions.executeWithoutResult(status -> assetRepository.findById(UUID.fromString(id)).orElseThrow().markThumbnail(false));
        libraryService.scanNow(libraryId);
        mockMvc.perform(get("/api/v1/assets/{id}", id).header(HttpHeaders.AUTHORIZATION, "Bearer " + user))
                .andExpect(jsonPath("$.status").value("ACTIVE"))
                .andExpect(jsonPath("$.edited").value(true))
                .andExpect(jsonPath("$.hasThumbnail").value(true))
                .andExpect(jsonPath("$.width").value(40));
        final byte[] preview = mockMvc.perform(get("/api/v1/assets/{id}/preview", id).header(HttpHeaders.AUTHORIZATION, "Bearer " + user))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsByteArray();
        final java.awt.image.BufferedImage decoded = javax.imageio.ImageIO.read(new java.io.ByteArrayInputStream(preview));
        assertThat(decoded.getHeight()).isGreaterThan(decoded.getWidth());
        assertThat(edit).exists();

        // Modified: the asset becomes a tombstone and its edit is discarded.
        Files.write(moved, TestImages.jpeg(121, 80, Color.GREEN));
        libraryService.scanNow(libraryId);
        mockMvc.perform(get("/api/v1/sync/changes").header(HttpHeaders.AUTHORIZATION, "Bearer " + user))
                .andExpect(jsonPath("$.items[?(@.id == '" + id + "')].status").value(org.hamcrest.Matchers.contains("DELETED")))
                .andExpect(jsonPath("$.items[?(@.id == '" + id + "')].edited").value(org.hamcrest.Matchers.contains(false)));
        assertThat(edit).doesNotExist();
        mockMvc.perform(get("/api/v1/assets").header(HttpHeaders.AUTHORIZATION, "Bearer " + user))
                .andExpect(jsonPath("$.items", hasSize(1)))
                .andExpect(jsonPath("$.items[0].edited").value(false));
    }

    private org.springframework.test.web.servlet.ResultActions issues(final String admin, final UUID libraryId) throws Exception {
        return mockMvc.perform(get("/api/v1/admin/libraries/{id}/issues", libraryId).header(HttpHeaders.AUTHORIZATION, "Bearer " + admin))
                .andExpect(status().isOk());
    }

    @Test
    void originFilterSeparatesUploadsAndLibraries() throws Exception {
        final String admin = loginAsAdmin();
        final String username = "ori" + UUID.randomUUID().toString().substring(0, 8);
        final String otherName = "oro" + UUID.randomUUID().toString().substring(0, 8);
        final String userId = createUser(admin, username);
        final String otherId = createUser(admin, otherName);
        final String user = login(username, "password-123");
        final String other = login(otherName, "password-123");

        final Path dir = Files.createTempDirectory("smegshots-library-");
        Files.write(dir.resolve("IMG_20260102_120000.jpg"), TestImages.jpeg(310, 200, Color.CYAN));
        Files.write(dir.resolve("IMG_20260105_120000.jpg"), TestImages.jpeg(320, 200, Color.MAGENTA));
        final UUID libraryId = createLibrary(admin, userId, dir);
        final Path otherDir = Files.createTempDirectory("smegshots-library-");
        Files.write(otherDir.resolve("IMG_20260106_120000.jpg"), TestImages.jpeg(330, 200, Color.ORANGE));
        final UUID otherLibraryId = createLibrary(admin, otherId, otherDir);
        upload(user, "u1.jpg", "2026-01-01T11:00:00Z", 1);
        upload(user, "u3.jpg", "2026-01-03T11:00:00Z", 3);
        upload(user, "u4.jpg", "2026-01-04T11:00:00Z", 4);
        upload(other, "p7.jpg", "2026-01-07T11:00:00Z", 7);

        mockMvc.perform(get("/api/v1/me/libraries").header(HttpHeaders.AUTHORIZATION, "Bearer " + user))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(1)))
                .andExpect(jsonPath("$[0].id").value(libraryId.toString()))
                .andExpect(jsonPath("$[0].name").value("Archive"))
                .andExpect(jsonPath("$[0].fileCount").value(2))
                .andExpect(jsonPath("$[0].path").doesNotExist());

        final String uploads = "default";
        final String library = libraryId.toString();
        origin(user, null, "limit", "10").andExpect(jsonPath("$.items", hasSize(5)));
        origin(user, "all", "limit", "10").andExpect(jsonPath("$.items", hasSize(5)));
        origin(user, uploads, "limit", "10").andExpect(jsonPath("$.items[*].fileName").value(contains("u4.jpg", "u3.jpg", "u1.jpg")));
        origin(user, library, "limit", "10")
                .andExpect(jsonPath("$.items[*].fileName").value(contains("IMG_20260105_120000.jpg", "IMG_20260102_120000.jpg")))
                .andExpect(jsonPath("$.items[*].libraryId").value(everyItem(is(library))));
        // Another user's library or an unknown id matches nothing; a malformed value is rejected.
        origin(user, otherLibraryId.toString(), "limit", "10").andExpect(jsonPath("$.items", hasSize(0)));
        origin(user, UUID.randomUUID().toString(), "limit", "10").andExpect(jsonPath("$.items", hasSize(0)));
        mockMvc.perform(get("/api/v1/assets").param("origin", "elsewhere").header(HttpHeaders.AUTHORIZATION, "Bearer " + user))
                .andExpect(status().isBadRequest());
        mockMvc.perform(get("/api/v1/assets/days").param("origin", "elsewhere").header(HttpHeaders.AUTHORIZATION, "Bearer " + user))
                .andExpect(status().isBadRequest());

        // Every position of the timeline honours the filter: cursor, day and newerThan.
        final MvcResult first = origin(user, uploads, "limit", "1").andExpect(jsonPath("$.items[*].fileName").value(contains("u4.jpg"))).andReturn();
        final String cursor = JsonPath.read(first.getResponse().getContentAsString(), "$.nextCursor");
        origin(user, uploads, "cursor", cursor).andExpect(jsonPath("$.items[*].fileName").value(contains("u3.jpg", "u1.jpg")));
        final MvcResult jump = origin(user, uploads, "day", "2026-01-02").andExpect(jsonPath("$.items[*].fileName").value(contains("u1.jpg"))).andReturn();
        final String prev = JsonPath.read(jump.getResponse().getContentAsString(), "$.prevCursor");
        origin(user, uploads, "newerThan", prev).andExpect(jsonPath("$.items[*].fileName").value(contains("u4.jpg", "u3.jpg")));
        final MvcResult libraryJump = origin(user, library, "day", "2026-01-04")
                .andExpect(jsonPath("$.items[*].fileName").value(contains("IMG_20260102_120000.jpg"))).andReturn();
        final String libraryPrev = JsonPath.read(libraryJump.getResponse().getContentAsString(), "$.prevCursor");
        origin(user, library, "newerThan", libraryPrev).andExpect(jsonPath("$.items[*].fileName").value(contains("IMG_20260105_120000.jpg")));

        mockMvc.perform(get("/api/v1/assets/days").param("origin", uploads).header(HttpHeaders.AUTHORIZATION, "Bearer " + user))
                .andExpect(jsonPath("$[*].day").value(contains("2026-01-04", "2026-01-03", "2026-01-01")));
        mockMvc.perform(get("/api/v1/assets/days").param("origin", library).header(HttpHeaders.AUTHORIZATION, "Bearer " + user))
                .andExpect(jsonPath("$[*].day").value(contains("2026-01-05", "2026-01-02")))
                .andExpect(jsonPath("$[*].count").value(contains(1, 1)));

        // A partner's uploads merged into the timeline count as "default"; their library never matches.
        mockMvc.perform(put("/api/v1/sharing/partners/{id}", userId).header(HttpHeaders.AUTHORIZATION, "Bearer " + other))
                .andExpect(status().isCreated());
        mockMvc.perform(put("/api/v1/sharing/incoming/{id}", otherId).header(HttpHeaders.AUTHORIZATION, "Bearer " + user)
                .contentType(MediaType.APPLICATION_JSON).content("{\"showInTimeline\":true}")).andExpect(status().isOk());
        origin(user, null, "limit", "10").andExpect(jsonPath("$.items", hasSize(7)));
        origin(user, uploads, "limit", "10").andExpect(jsonPath("$.items[*].fileName").value(contains("p7.jpg", "u4.jpg", "u3.jpg", "u1.jpg")));
        origin(user, library, "limit", "10").andExpect(jsonPath("$.items", hasSize(2)));
        origin(user, otherLibraryId.toString(), "limit", "10").andExpect(jsonPath("$.items", hasSize(0)));
        mockMvc.perform(get("/api/v1/assets/days").param("origin", uploads).header(HttpHeaders.AUTHORIZATION, "Bearer " + user))
                .andExpect(jsonPath("$[*].day").value(contains("2026-01-07", "2026-01-04", "2026-01-03", "2026-01-01")));
    }

    private org.springframework.test.web.servlet.ResultActions origin(final String token, final String origin, final String param, final String value)
            throws Exception {
        final var request = get("/api/v1/assets").param(param, value).header(HttpHeaders.AUTHORIZATION, "Bearer " + token);
        return mockMvc.perform(origin == null ? request : request.param("origin", origin)).andExpect(status().isOk());
    }

    private UUID createLibrary(final String admin, final String ownerId, final Path dir) throws Exception {
        final MvcResult created = mockMvc.perform(post("/api/v1/admin/libraries").header(HttpHeaders.AUTHORIZATION, "Bearer " + admin)
                        .contentType(MediaType.APPLICATION_JSON).content(libraryJson(ownerId, dir)))
                .andExpect(status().isCreated()).andReturn();
        final UUID libraryId = UUID.fromString(JsonPath.read(created.getResponse().getContentAsString(), "$.id"));
        awaitIdle(libraryId);
        libraryService.scanNow(libraryId);
        return libraryId;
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
                        .content("{\"username\":\"" + username + "\",\"password\":\"password-123\",\"displayName\":\"Lib\",\"admin\":false}"))
                .andExpect(status().isCreated()).andReturn();
        return JsonPath.read(result.getResponse().getContentAsString(), "$.id");
    }

    private static String libraryJson(final String ownerId, final Path path) {
        return "{\"ownerId\":\"" + ownerId + "\",\"name\":\"Archive\",\"path\":\"" + path + "\"}";
    }
}
