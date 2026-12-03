package net.objecthunter.smegshots.config;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** Server-wide settings the apps need; the same for every signed-in user. */
@RestController
@RequestMapping("/api/v1/config")
public class ServerConfigController {

    /** {@code styleUrl} is null when the admin cleared it; the apps then use their built-in default. */
    public record MapConfig(String styleUrl) {
    }

    public record ServerConfig(MapConfig map) {
    }

    private final ServerConfig config;

    public ServerConfigController(final SmegshotsProperties properties) {
        final String styleUrl = properties.map().styleUrl();
        this.config = new ServerConfig(new MapConfig(styleUrl == null || styleUrl.isBlank() ? null : styleUrl.strip()));
    }

    @GetMapping
    public ServerConfig config() {
        return config;
    }
}
