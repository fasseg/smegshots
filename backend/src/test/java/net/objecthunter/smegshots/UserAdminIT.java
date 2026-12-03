package net.objecthunter.smegshots;

import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class UserAdminIT extends IntegrationTestBase {

    @Test
    void adminCreatesUsersAndUsersManageTheirOwnPassword() throws Exception {
        final String admin = loginAsAdmin();
        final String username = "u" + UUID.randomUUID().toString().substring(0, 8);
        mockMvc.perform(post("/api/v1/admin/users").header(HttpHeaders.AUTHORIZATION, "Bearer " + admin)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(userJson(username)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.username").value(username))
                .andExpect(jsonPath("$.admin").value(false));
        mockMvc.perform(post("/api/v1/admin/users").header(HttpHeaders.AUTHORIZATION, "Bearer " + admin)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(userJson(username)))
                .andExpect(status().isConflict());

        final String user = login(username, "password-123");
        mockMvc.perform(get("/api/v1/me").header(HttpHeaders.AUTHORIZATION, "Bearer " + user))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.username").value(username));
        mockMvc.perform(get("/api/v1/admin/users").header(HttpHeaders.AUTHORIZATION, "Bearer " + user))
                .andExpect(status().isForbidden());

        mockMvc.perform(put("/api/v1/me/password").header(HttpHeaders.AUTHORIZATION, "Bearer " + user)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"currentPassword":"wrong","newPassword":"new-password-1"}"""))
                .andExpect(status().isBadRequest());
        mockMvc.perform(put("/api/v1/me/password").header(HttpHeaders.AUTHORIZATION, "Bearer " + user)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"currentPassword":"password-123","newPassword":"new-password-1"}"""))
                .andExpect(status().isNoContent());
        login(username, "new-password-1");

        mockMvc.perform(post("/api/v1/auth/logout").header(HttpHeaders.AUTHORIZATION, "Bearer " + user))
                .andExpect(status().isNoContent());
        mockMvc.perform(get("/api/v1/me").header(HttpHeaders.AUTHORIZATION, "Bearer " + user))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void adminEditsUsersWithLockoutGuards() throws Exception {
        final String admin = loginAsAdmin();
        final String username = "e" + UUID.randomUUID().toString().substring(0, 8);
        final String created = mockMvc.perform(post("/api/v1/admin/users").header(HttpHeaders.AUTHORIZATION, "Bearer " + admin)
                        .contentType(MediaType.APPLICATION_JSON).content(userJson(username)))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        final String id = com.jayway.jsonpath.JsonPath.read(created, "$.id");
        final String userToken = login(username, "password-123");

        final String renamed = username + "x";
        mockMvc.perform(put("/api/v1/admin/users/{id}", id).header(HttpHeaders.AUTHORIZATION, "Bearer " + admin)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"username\":\"" + renamed + "\",\"displayName\":\"Renamed\",\"admin\":true}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.username").value(renamed))
                .andExpect(jsonPath("$.displayName").value("Renamed"))
                .andExpect(jsonPath("$.admin").value(true));
        mockMvc.perform(put("/api/v1/admin/users/{id}", id).header(HttpHeaders.AUTHORIZATION, "Bearer " + admin)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"username\":\"admin\",\"displayName\":\"X\",\"admin\":true}"))
                .andExpect(status().isConflict());
        mockMvc.perform(put("/api/v1/admin/users/{id}", id).header(HttpHeaders.AUTHORIZATION, "Bearer " + userToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"username\":\"" + renamed + "\",\"displayName\":\"Self\",\"admin\":false}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("You cannot remove your own admin role"));
        mockMvc.perform(put("/api/v1/admin/users/{id}", id).header(HttpHeaders.AUTHORIZATION, "Bearer " + admin)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"username\":\"" + renamed + "\",\"displayName\":\"Renamed\",\"admin\":false}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.admin").value(false));

        mockMvc.perform(put("/api/v1/admin/users/{id}/password", id).header(HttpHeaders.AUTHORIZATION, "Bearer " + admin)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"newPassword\":\"short\"}"))
                .andExpect(status().isBadRequest());
        mockMvc.perform(put("/api/v1/admin/users/{id}/password", id).header(HttpHeaders.AUTHORIZATION, "Bearer " + admin)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"newPassword\":\"reset-password-1\"}"))
                .andExpect(status().isNoContent());
        mockMvc.perform(get("/api/v1/me").header(HttpHeaders.AUTHORIZATION, "Bearer " + userToken))
                .andExpect(status().isUnauthorized());
        login(renamed, "reset-password-1");
        mockMvc.perform(put("/api/v1/admin/users/{id}", id).header(HttpHeaders.AUTHORIZATION, "Bearer " + login(renamed, "reset-password-1"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"username\":\"" + renamed + "\",\"displayName\":\"X\",\"admin\":true}"))
                .andExpect(status().isForbidden());
    }

    @Test
    void wrongPasswordIsRejected() throws Exception {
        mockMvc.perform(post("/api/v1/auth/login").contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"username":"admin","password":"nope","deviceName":"test"}"""))
                .andExpect(status().isUnauthorized());
    }

    private static String userJson(final String username) {
        return """
                {"username":"%s","password":"password-123","displayName":"User","admin":false}""".formatted(username);
    }
}
