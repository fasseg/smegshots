package net.objecthunter.smegshots.config;

import java.net.URI;
import java.util.List;
import java.util.Optional;

import net.objecthunter.smegshots.auth.AuthService;
import net.objecthunter.smegshots.auth.TokenAuthenticationFilter;
import jakarta.servlet.DispatcherType;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.crypto.factory.PasswordEncoderFactories;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.UsernamePasswordAuthenticationFilter;
import org.springframework.web.cors.CorsConfiguration;

@Configuration
@EnableWebSecurity
public class SecurityConfig {

    @Bean
    public PasswordEncoder passwordEncoder() {
        return PasswordEncoderFactories.createDelegatingPasswordEncoder();
    }

    @Bean
    public SecurityFilterChain securityFilterChain(
            final HttpSecurity http,
            final AuthService authService,
            final SmegshotsProperties properties) throws Exception {
        http.csrf(AbstractHttpConfigurer::disable)
                .httpBasic(AbstractHttpConfigurer::disable)
                .formLogin(AbstractHttpConfigurer::disable)
                .logout(AbstractHttpConfigurer::disable)
                .sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .authorizeHttpRequests(auth -> auth
                        .dispatcherTypeMatchers(DispatcherType.ERROR, DispatcherType.FORWARD).permitAll()
                        .requestMatchers(HttpMethod.POST, "/api/v1/auth/login").permitAll()
                        .requestMatchers(HttpMethod.OPTIONS, "/**").permitAll()
                        .requestMatchers("/actuator/health").permitAll()
                        .requestMatchers("/api/v1/admin/**").hasRole("ADMIN")
                        .requestMatchers("/api/**").authenticated()
                        .requestMatchers(HttpMethod.GET, "/**").permitAll()
                        .anyRequest().denyAll())
                // Set unless a response brings its own, as file responses do.
                .headers(headers -> headers.contentSecurityPolicy(csp -> csp.policyDirectives(webAppPolicy(properties.map().styleUrl()))))
                .exceptionHandling(handling -> handling
                        .authenticationEntryPoint((request, response, ex) ->
                                response.sendError(HttpServletResponse.SC_UNAUTHORIZED, "Authentication required"))
                        .accessDeniedHandler((request, response, ex) ->
                                response.sendError(HttpServletResponse.SC_FORBIDDEN, "Access denied")))
                .addFilterBefore(new TokenAuthenticationFilter(authService), UsernamePasswordAuthenticationFilter.class);

        final List<String> origins = properties.cors().origins();
        if (!origins.isEmpty()) {
            http.cors(cors -> cors.configurationSource(request -> {
                final CorsConfiguration configuration = new CorsConfiguration();
                configuration.setAllowedOrigins(origins);
                configuration.setAllowedMethods(List.of("GET", "POST", "PUT", "DELETE", "OPTIONS"));
                configuration.setAllowedHeaders(List.of("*", TokenAuthenticationFilter.SHOW_HIDDEN_HEADER));
                configuration.setExposedHeaders(List.of(HttpHeaders.CONTENT_DISPOSITION, "X-Upload-Complete",
                        TokenAuthenticationFilter.SHOW_HIDDEN_HEADER));
                return configuration;
            }));
        }
        return http.build();
    }

    /**
     * What the web app may load: its own scripts only, so injected markup cannot run any. The map needs a worker
     * from a blob and fetches its style, tiles, fonts and icons from whatever hosts the style names, hence any HTTPS
     * host for requests and images, plus the configured style's own host when that is plain HTTP.
     */
    static String webAppPolicy(final String mapStyleUrl) {
        final String mapHost = plainHttpOrigin(mapStyleUrl).map(origin -> " " + origin).orElse("");
        return String.join("; ",
                "default-src 'self'",
                "script-src 'self'",
                "style-src 'self' 'unsafe-inline'",
                "img-src 'self' data: blob: https:" + mapHost,
                "media-src 'self' blob:",
                "connect-src 'self' https:" + mapHost,
                "worker-src 'self' blob:",
                "child-src 'self' blob:",
                "object-src 'none'",
                "base-uri 'self'",
                "form-action 'self'",
                "frame-ancestors 'none'");
    }

    private static Optional<String> plainHttpOrigin(final String url) {
        if (url == null || url.isBlank()) {
            return Optional.empty();
        }
        try {
            final URI uri = URI.create(url.strip());
            if (!"http".equalsIgnoreCase(uri.getScheme()) || uri.getHost() == null) {
                return Optional.empty();
            }
            final String host = uri.getHost().contains(":") && !uri.getHost().startsWith("[") ? "[" + uri.getHost() + "]" : uri.getHost();
            return Optional.of("http://" + host + (uri.getPort() < 0 ? "" : ":" + uri.getPort()));
        } catch (final IllegalArgumentException e) {
            return Optional.empty();
        }
    }
}
