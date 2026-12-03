package net.objecthunter.smegshots.bootstrap;

import java.security.SecureRandom;
import java.util.Base64;

import net.objecthunter.smegshots.config.SmegshotsProperties;
import net.objecthunter.smegshots.user.UserService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.stereotype.Component;

/** Creates the first admin account on an empty database. */
@Component
public class AdminBootstrap implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(AdminBootstrap.class);
    private static final String ADMIN_USERNAME = "admin";

    private final UserService userService;
    private final SmegshotsProperties properties;

    public AdminBootstrap(final UserService userService, final SmegshotsProperties properties) {
        this.userService = userService;
        this.properties = properties;
    }

    @Override
    public void run(final ApplicationArguments args) {
        if (userService.hasUsers()) {
            return;
        }
        final String configured = properties.admin().initialPassword();
        final String password = configured.isBlank() ? generatePassword() : configured;
        userService.createUser(ADMIN_USERNAME, password, "Administrator", true);
        if (configured.isBlank()) {
            log.warn("Created initial admin user '{}' with generated password: {}", ADMIN_USERNAME, password);
        } else {
            log.info("Created initial admin user '{}' with the configured password", ADMIN_USERNAME);
        }
    }

    private static String generatePassword() {
        final byte[] bytes = new byte[18];
        new SecureRandom().nextBytes(bytes);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }
}
