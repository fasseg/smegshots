package net.objecthunter.smegshots;

import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class ServerConfigIT extends IntegrationTestBase {

    @Test
    void tellsSignedInUsersTheMapStyle() throws Exception {
        mockMvc.perform(get("/api/v1/config")).andExpect(status().isUnauthorized());
        mockMvc.perform(get("/api/v1/config").header(HttpHeaders.AUTHORIZATION, "Bearer " + loginAsAdmin()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.map.styleUrl").value("https://tiles.openfreemap.org/styles/dark"));
    }
}
