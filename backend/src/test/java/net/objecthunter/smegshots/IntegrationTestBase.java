package net.objecthunter.smegshots;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;

import com.jayway.jsonpath.JsonPath;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest(properties = {
        "smegshots.admin.initial-password=" + IntegrationTestBase.ADMIN_PASSWORD,
        "smegshots.media.ffprobe-path=/nonexistent/ffprobe",
        "smegshots.media.ffmpeg-path=/nonexistent/ffmpeg",
        "smegshots.maintenance.startup-delay=3650d"})
@AutoConfigureMockMvc
@Import(EmbeddedPostgresConfig.class)
public abstract class IntegrationTestBase {

    public static final String ADMIN_PASSWORD = "admin-secret-1";

    private static final Path STORAGE;

    static {
        try {
            STORAGE = Files.createTempDirectory("smegshots-it-");
        } catch (final IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    @DynamicPropertySource
    static void storageRoot(final DynamicPropertyRegistry registry) {
        registry.add("smegshots.storage.root", STORAGE::toString);
    }

    @Autowired
    protected MockMvc mockMvc;

    protected static Path storageRoot() {
        return STORAGE;
    }

    protected String login(final String username, final String password) throws Exception {
        final String body = mockMvc.perform(post("/api/v1/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"username":"%s","password":"%s","deviceName":"test"}""".formatted(username, password)))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        return JsonPath.read(body, "$.token");
    }

    protected String loginAsAdmin() throws Exception {
        return login("admin", ADMIN_PASSWORD);
    }
}
