package net.objecthunter.smegshots.auth;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.HexFormat;
import java.util.Optional;
import java.util.UUID;

import net.objecthunter.smegshots.common.Timestamps;
import net.objecthunter.smegshots.config.SmegshotsProperties;
import net.objecthunter.smegshots.error.TooManyRequestsException;
import net.objecthunter.smegshots.error.UnauthorizedException;
import net.objecthunter.smegshots.user.User;
import net.objecthunter.smegshots.user.UserRepository;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class AuthService {

    private static final SecureRandom RANDOM = new SecureRandom();
    private static final Duration LAST_USED_GRANULARITY = Duration.ofMinutes(5);

    private final ApiTokenRepository tokenRepository;
    private final UserRepository userRepository;
    private final PasswordEncoder passwordEncoder;
    private final LoginThrottle throttle;
    private final Duration tokenIdleTimeout;
    private final Clock clock;
    /** Checked for unknown user names, so they take as long to refuse as a wrong password. */
    private final String decoyHash;

    public AuthService(
            final ApiTokenRepository tokenRepository,
            final UserRepository userRepository,
            final PasswordEncoder passwordEncoder,
            final LoginThrottle throttle,
            final SmegshotsProperties properties,
            final Clock clock) {
        this.tokenRepository = tokenRepository;
        this.userRepository = userRepository;
        this.passwordEncoder = passwordEncoder;
        this.throttle = throttle;
        this.tokenIdleTimeout = properties.auth().tokenIdleTimeout();
        this.clock = clock;
        this.decoyHash = passwordEncoder.encode(randomSecret());
    }

    public record Login(String token, User user) {
    }

    /**
     * {@code address} is where the request came from, for counting wrong passwords.
     *
     * @throws TooManyRequestsException after too many wrong passwords, also for the right one
     * @throws UnauthorizedException    for a wrong user name or password
     */
    @Transactional
    public Login login(final String username, final String password, final String deviceName, final String address) {
        throttle.blockedFor(username, address).ifPresent(wait -> {
            final long minutes = Math.max(1, wait.plusSeconds(59).toMinutes());
            throw new TooManyRequestsException(
                    "Too many failed sign-in attempts. Try again in " + minutes + (minutes == 1 ? " minute." : " minutes."), wait);
        });
        final Optional<User> found = userRepository.findByUsername(username);
        final boolean matches = passwordEncoder.matches(password, found.map(User::getPasswordHash).orElse(decoyHash));
        if (found.isEmpty() || !matches) {
            throttle.failed(username, address);
            throw new UnauthorizedException("Invalid username or password");
        }
        throttle.succeeded(username, address);
        final User user = found.get();
        final Instant now = Timestamps.now(clock);
        tokenRepository.deleteUnusedSince(now.minus(tokenIdleTimeout));
        final String token = randomSecret();
        final ApiToken apiToken = ApiToken.builder()
                .id(UUID.randomUUID())
                .userId(user.getId())
                .tokenHash(hash(token))
                .deviceName(deviceName)
                .createdAt(now)
                .build();
        tokenRepository.save(apiToken);
        return new Login(token, user);
    }

    /** Empty for an unknown token and for one that was not used for longer than the idle timeout; that one is deleted. */
    @Transactional
    public Optional<AuthenticatedUser> authenticate(final String token) {
        final Instant now = Timestamps.now(clock);
        return tokenRepository.findByTokenHash(hash(token)).flatMap(apiToken -> {
            final Instant lastSeen = apiToken.getLastUsedAt() == null ? apiToken.getCreatedAt() : apiToken.getLastUsedAt();
            if (lastSeen.plus(tokenIdleTimeout).isBefore(now)) {
                tokenRepository.delete(apiToken);
                return Optional.empty();
            }
            return userRepository.findById(apiToken.getUserId()).map(user -> {
                touch(apiToken, now);
                return AuthenticatedUser.builder()
                        .id(user.getId())
                        .username(user.getUsername())
                        .admin(user.isAdmin())
                        .tokenId(apiToken.getId())
                        .build();
            });
        });
    }

    @Transactional
    public void logout(final UUID tokenId) {
        tokenRepository.deleteById(tokenId);
    }

    private void touch(final ApiToken apiToken, final Instant now) {
        final Instant lastUsed = apiToken.getLastUsedAt();
        if (lastUsed == null || lastUsed.plus(LAST_USED_GRANULARITY).isBefore(now)) {
            apiToken.touch(now);
        }
    }

    private static String randomSecret() {
        final byte[] secret = new byte[32];
        RANDOM.nextBytes(secret);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(secret);
    }

    static String hash(final String token) {
        try {
            final MessageDigest digest = MessageDigest.getInstance("SHA-256");
            return HexFormat.of().formatHex(digest.digest(token.getBytes(StandardCharsets.UTF_8)));
        } catch (final NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 unavailable", e);
        }
    }
}
