package net.objecthunter.smegshots;

import java.awt.Color;
import java.util.UUID;

import com.jayway.jsonpath.JsonPath;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.web.servlet.ResultActions;

import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.startsWith;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** A user's file must never act as a page of the site: no script-capable uploads, and files are served sandboxed. */
class UploadedFileSafetyIT extends IntegrationTestBase {

    private static final String SVG = "<svg xmlns=\"http://www.w3.org/2000/svg\"><script>alert(1)</script></svg>";

    @Autowired
    private JdbcTemplate jdbc;

    private String token;

    @BeforeEach
    void createUser() throws Exception {
        final String admin = loginAsAdmin();
        final String username = "user" + UUID.randomUUID().toString().substring(0, 8);
        mockMvc.perform(post("/api/v1/admin/users")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + admin)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"username":"%s","password":"password-123","displayName":"Test User","admin":false}"""
                                .formatted(username)))
                .andExpect(status().isCreated());
        token = login(username, "password-123");
    }

    @Test
    void svgAndOtherDocumentTypesAreRefused() throws Exception {
        final byte[] svg = TestImages.utf8(SVG);
        upload(svg, "x.svg", "image/svg+xml").andExpect(status().isUnsupportedMediaType());
        upload(svg, "x.svg", "IMAGE/SVG+XML").andExpect(status().isUnsupportedMediaType());
        upload(svg, "x.jpg", "image/jpeg; charset=utf-8").andExpect(status().isUnsupportedMediaType());
        mockMvc.perform(post("/api/v1/assets/uploads").header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"checksum":"%s","fileName":"x.svg","mimeType":"image/svg+xml","size":%d}"""
                                .formatted(TestImages.sha256(svg), svg.length)))
                .andExpect(status().isUnsupportedMediaType());
    }

    @Test
    void knownFormatsAreShownInlineButSandboxed() throws Exception {
        final String id = idOf(upload(TestImages.jpeg(32, 32, Color.BLUE), "IMG_1.jpg", "image/jpeg").andExpect(status().isCreated()));
        for (final String file : new String[] {"original", "preview", "thumbnail"}) {
            mockMvc.perform(get("/api/v1/assets/{id}/{file}", id, file).header(HttpHeaders.AUTHORIZATION, "Bearer " + token))
                    .andExpect(status().isOk())
                    .andExpect(header().string(HttpHeaders.CONTENT_TYPE, "image/jpeg"))
                    .andExpect(header().string(HttpHeaders.CONTENT_DISPOSITION, startsWith("inline;")))
                    .andExpect(header().string("Content-Security-Policy", startsWith("sandbox;")))
                    .andExpect(header().string("X-Content-Type-Options", "nosniff"));
        }
    }

    /** Sandboxed, Chrome's video viewer cannot load the file; scripts stay forbidden. */
    @Test
    void videosPlayInATabWithoutTheSandbox() throws Exception {
        final String id = idOf(upload(TestImages.utf8("no real video"), "clip.mp4", "video/mp4").andExpect(status().isCreated()));
        mockMvc.perform(get("/api/v1/assets/{id}/original", id).header(HttpHeaders.AUTHORIZATION, "Bearer " + token))
                .andExpect(status().isOk())
                .andExpect(header().string(HttpHeaders.CONTENT_DISPOSITION, startsWith("inline;")))
                .andExpect(header().string("Content-Security-Policy", startsWith("default-src 'none';")));
    }

    @Test
    void unknownFormatsAreDownloads() throws Exception {
        final byte[] bytes = TestImages.utf8("not really a picture");
        final String id = idOf(upload(bytes, "scan.xyz", "image/x-unheard-of").andExpect(status().isCreated()));
        mockMvc.perform(get("/api/v1/assets/{id}/original", id).header(HttpHeaders.AUTHORIZATION, "Bearer " + token))
                .andExpect(status().isOk())
                .andExpect(header().string(HttpHeaders.CONTENT_TYPE, "image/x-unheard-of"))
                .andExpect(header().string(HttpHeaders.CONTENT_DISPOSITION, startsWith("attachment;")))
                .andExpect(header().string("Content-Security-Policy", startsWith("sandbox;")));
    }

    /** Rows stored before uploads were checked may still carry a document type. */
    @Test
    void anSvgStoredEarlierIsServedAsPlainBytes() throws Exception {
        final String id = idOf(upload(TestImages.utf8(SVG), "x.png", "image/png").andExpect(status().isCreated()));
        jdbc.update("update assets set mime_type = 'image/svg+xml', original_file_name = 'x.svg' where id = ?", UUID.fromString(id));
        mockMvc.perform(get("/api/v1/assets/{id}/original", id).header(HttpHeaders.AUTHORIZATION, "Bearer " + token))
                .andExpect(status().isOk())
                .andExpect(header().string(HttpHeaders.CONTENT_TYPE, MediaType.APPLICATION_OCTET_STREAM_VALUE))
                .andExpect(header().string(HttpHeaders.CONTENT_DISPOSITION, startsWith("attachment;")))
                .andExpect(header().string(HttpHeaders.CONTENT_DISPOSITION, containsString("x.svg")))
                .andExpect(header().string("Content-Security-Policy", startsWith("sandbox;")));
    }

    private ResultActions upload(final byte[] bytes, final String name, final String mimeType) throws Exception {
        final String json = """
                {"checksum":"%s","fileName":"%s","mimeType":"%s","timeZone":"Europe/Berlin"}"""
                .formatted(TestImages.sha256(bytes), name, mimeType);
        return mockMvc.perform(multipart("/api/v1/assets")
                .file(new MockMultipartFile("file", name, MediaType.APPLICATION_OCTET_STREAM_VALUE, bytes))
                .file(new MockMultipartFile("metadata", "", MediaType.APPLICATION_JSON_VALUE, TestImages.utf8(json)))
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + token));
    }

    private static String idOf(final ResultActions result) throws Exception {
        return JsonPath.read(result.andReturn().getResponse().getContentAsString(), "$.id");
    }
}
