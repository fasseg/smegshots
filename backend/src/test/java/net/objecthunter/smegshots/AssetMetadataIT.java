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

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.hasItem;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.not;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class AssetMetadataIT extends IntegrationTestBase {

    private static final String IFD0_TAGS = "$.groups[?(@.name == 'Exif IFD0')].tags[*]";

    @Test
    void ownerAndPartnersReadAllMetadataOfTheOriginal() throws Exception {
        final String admin = loginAsAdmin();
        final String ownerName = "mdo" + UUID.randomUUID().toString().substring(0, 8);
        final String partnerName = "mdp" + UUID.randomUUID().toString().substring(0, 8);
        final String strangerName = "mds" + UUID.randomUUID().toString().substring(0, 8);
        createUser(admin, ownerName);
        final String partnerId = createUser(admin, partnerName);
        createUser(admin, strangerName);
        final String owner = login(ownerName, "password-123");
        final String partner = login(partnerName, "password-123");
        final String stranger = login(strangerName, "password-123");
        final String id = upload(owner, photo(Color.ORANGE), "IMG_0042.jpg");

        final MvcResult result = mockMvc.perform(get("/api/v1/assets/{id}/metadata", id).header(HttpHeaders.AUTHORIZATION, "Bearer " + owner))
                .andExpect(status().isOk())
                .andExpect(header().string(HttpHeaders.CACHE_CONTROL, "private, max-age=86400"))
                .andExpect(jsonPath("$.assetId").value(id))
                .andExpect(jsonPath("$.fileName").value("IMG_0042.jpg"))
                .andExpect(jsonPath("$.errors", hasSize(0)))
                .andExpect(jsonPath("$.groups[*].name", hasItem("Exif IFD0")))
                .andExpect(jsonPath("$.groups[*].name", hasItem("Exif SubIFD")))
                .andExpect(jsonPath("$.groups[*].name", hasItem("JPEG")))
                .andExpect(jsonPath("$.groups[*].name", hasItem("File Type")))
                .andExpect(jsonPath("$.groups[*].name", hasItem("XMP")))
                .andExpect(jsonPath("$.groups[*].name", not(hasItem("File"))))
                .andExpect(jsonPath(IFD0_TAGS + ".name", hasItem("Make")))
                .andExpect(jsonPath(IFD0_TAGS + ".value", hasItem("SmegCam")))
                .andExpect(jsonPath("$.groups[?(@.name == 'Exif IFD0')].tags[?(@.name == 'Make')].id", contains(TestExif.MAKE)))
                .andExpect(jsonPath("$.groups[?(@.name == 'Exif SubIFD')].tags[*].value", hasItem("2026:09:26 11:28:26")))
                .andExpect(jsonPath("$.groups[?(@.name == 'XMP')].tags[?(@.name == 'xmp:CreatorTool')].value", contains("SmegEdit")))
                .andReturn();
        assertThat(result.getResponse().getContentAsString()).doesNotContain(storageRoot().toString());

        // Strangers get 404; partners may read shared assets.
        mockMvc.perform(get("/api/v1/assets/{id}/metadata", id).header(HttpHeaders.AUTHORIZATION, "Bearer " + stranger))
                .andExpect(status().isNotFound());
        mockMvc.perform(get("/api/v1/assets/{id}/metadata", id).header(HttpHeaders.AUTHORIZATION, "Bearer " + partner))
                .andExpect(status().isNotFound());
        mockMvc.perform(put("/api/v1/sharing/partners/{id}", partnerId).header(HttpHeaders.AUTHORIZATION, "Bearer " + owner))
                .andExpect(status().isCreated());
        mockMvc.perform(get("/api/v1/assets/{id}/metadata", id).header(HttpHeaders.AUTHORIZATION, "Bearer " + partner))
                .andExpect(status().isOk())
                .andExpect(jsonPath(IFD0_TAGS + ".value", hasItem("SmegCam")));
        mockMvc.perform(get("/api/v1/assets/{id}/metadata", UUID.randomUUID()).header(HttpHeaders.AUTHORIZATION, "Bearer " + owner))
                .andExpect(status().isNotFound());
    }

    @Test
    void hiddenAssetsReadableByOwnerOnly() throws Exception {
        final String admin = loginAsAdmin();
        final String ownerName = "mdh" + UUID.randomUUID().toString().substring(0, 8);
        final String partnerName = "mdq" + UUID.randomUUID().toString().substring(0, 8);
        createUser(admin, ownerName);
        final String partnerId = createUser(admin, partnerName);
        final String owner = login(ownerName, "password-123");
        final String partner = login(partnerName, "password-123");
        final String id = upload(owner, photo(Color.CYAN), "secret.jpg");
        mockMvc.perform(put("/api/v1/sharing/partners/{id}", partnerId).header(HttpHeaders.AUTHORIZATION, "Bearer " + owner))
                .andExpect(status().isCreated());
        mockMvc.perform(post("/api/v1/assets/hide").header(HttpHeaders.AUTHORIZATION, "Bearer " + owner)
                .contentType(MediaType.APPLICATION_JSON).content("{\"ids\":[\"" + id + "\"]}")).andExpect(status().isOk());
        final String otherSession = login(ownerName, "password-123");

        mockMvc.perform(get("/api/v1/assets/{id}/metadata", id).header(HttpHeaders.AUTHORIZATION, "Bearer " + owner))
                .andExpect(status().isOk());
        mockMvc.perform(get("/api/v1/assets/{id}/metadata", id).header(HttpHeaders.AUTHORIZATION, "Bearer " + otherSession))
                .andExpect(status().isOk());
        mockMvc.perform(get("/api/v1/assets/{id}/metadata", id).header(HttpHeaders.AUTHORIZATION, "Bearer " + partner))
                .andExpect(status().isNotFound());
    }

    /** A JPEG with IFD0 Make, an Exif SubIFD capture date and an XMP packet. */
    private static byte[] photo(final Color color) {
        final TestExif.Ifd ifd0 = new TestExif.Ifd()
                .ascii(TestExif.MAKE, "SmegCam")
                .children(TestExif.EXIF_IFD, new TestExif.Ifd().ascii(TestExif.DATE_TIME_ORIGINAL, "2026:09:26 11:28:26"));
        final byte[] withExif = TestExif.jpegWithExif(TestImages.jpeg(32, 24, color), TestExif.tiff(ifd0));
        return TestExif.jpegWithXmp(withExif, "xmp:CreatorTool=\"SmegEdit\"");
    }

    private String createUser(final String admin, final String username) throws Exception {
        final MvcResult result = mockMvc.perform(post("/api/v1/admin/users").header(HttpHeaders.AUTHORIZATION, "Bearer " + admin)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"username\":\"" + username + "\",\"password\":\"password-123\",\"displayName\":\"M\",\"admin\":false}"))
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
}
