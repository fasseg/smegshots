package net.objecthunter.smegshots;

import java.sql.Timestamp;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.ResultActions;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Password guessing is slowed down, unused sessions end, and a new password ends the other sessions. */
class SignInSafetyIT extends IntegrationTestBase {

    @Autowired
    private JdbcTemplate jdbc;

    @Test
    void tooManyWrongPasswordsBlockEvenTheRightOne() throws Exception {
        final String username = createUser();
        final String other = createUser();
        for (int i = 0; i < 10; i++) {
            attempt(username, "wrong-password").andExpect(status().isUnauthorized());
        }
        attempt(username, "wrong-password").andExpect(status().isTooManyRequests())
                .andExpect(header().exists(HttpHeaders.RETRY_AFTER))
                .andExpect(jsonPath("$.error").value("TOO_MANY_REQUESTS"));
        attempt(username, "password-123").andExpect(status().isTooManyRequests());
        attempt(other, "password-123").andExpect(status().isOk());
        attempt("nobody-" + UUID.randomUUID(), "password-123").andExpect(status().isUnauthorized());
    }

    @Test
    void aSessionUnusedForTooLongEnds() throws Exception {
        final String username = createUser();
        final String fresh = login(username, "password-123");
        final String stale = login(username, "password-123");
        me(stale).andExpect(status().isOk());
        final Timestamp longAgo = Timestamp.from(Instant.now().minus(91, ChronoUnit.DAYS));
        final UUID userId = jdbc.queryForObject("select id from users where username = ?", UUID.class, username);
        // The newest token of the user is the stale one.
        assertThat(jdbc.update("""
                update api_tokens set created_at = ?, last_used_at = ?
                where id = (select id from api_tokens where user_id = ? order by created_at desc limit 1)""",
                longAgo, longAgo, userId)).isEqualTo(1);

        me(stale).andExpect(status().isUnauthorized());
        me(fresh).andExpect(status().isOk());
        assertThat(jdbc.queryForObject("select count(*) from api_tokens where user_id = ?", Integer.class, userId)).isEqualTo(1);
    }

    @Test
    void changingThePasswordEndsTheOtherSessions() throws Exception {
        final String username = createUser();
        final String here = login(username, "password-123");
        final String elsewhere = login(username, "password-123");
        mockMvc.perform(put("/api/v1/me/password").header(HttpHeaders.AUTHORIZATION, "Bearer " + here)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"currentPassword":"password-123","newPassword":"new-password-1"}"""))
                .andExpect(status().isNoContent());
        me(here).andExpect(status().isOk());
        me(elsewhere).andExpect(status().isUnauthorized());
    }

    private String createUser() throws Exception {
        final String username = "s" + UUID.randomUUID().toString().substring(0, 8);
        mockMvc.perform(post("/api/v1/admin/users").header(HttpHeaders.AUTHORIZATION, "Bearer " + loginAsAdmin())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"username":"%s","password":"password-123","displayName":"Test User","admin":false}"""
                                .formatted(username)))
                .andExpect(status().isCreated());
        return username;
    }

    private ResultActions attempt(final String username, final String password) throws Exception {
        return mockMvc.perform(post("/api/v1/auth/login")
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                        {"username":"%s","password":"%s","deviceName":"test"}""".formatted(username, password)));
    }

    private ResultActions me(final String token) throws Exception {
        return mockMvc.perform(get("/api/v1/me").header(HttpHeaders.AUTHORIZATION, "Bearer " + token));
    }
}
