package net.objecthunter.smegshots.user;

import java.time.Clock;
import java.util.List;
import java.util.UUID;

import net.objecthunter.smegshots.auth.ApiTokenRepository;
import net.objecthunter.smegshots.common.Timestamps;
import net.objecthunter.smegshots.error.BadRequestException;
import net.objecthunter.smegshots.error.ConflictException;
import net.objecthunter.smegshots.error.NotFoundException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class UserService {

    private final UserRepository repository;
    private final ApiTokenRepository tokens;
    private final PasswordEncoder passwordEncoder;
    private final Clock clock;

    public UserService(
            final UserRepository repository,
            final ApiTokenRepository tokens,
            final PasswordEncoder passwordEncoder,
            final Clock clock) {
        this.repository = repository;
        this.tokens = tokens;
        this.passwordEncoder = passwordEncoder;
        this.clock = clock;
    }

    /** Admin edit; refuses changes that would lock everyone (or the acting admin) out of administration. */
    @Transactional
    public User updateUser(final UUID actingUserId, final UUID userId, final String username, final String displayName, final boolean admin) {
        final User user = getUser(userId);
        final String newUsername = username.strip();
        if (!newUsername.equals(user.getUsername()) && repository.existsByUsername(newUsername)) {
            throw new ConflictException("Username already taken");
        }
        if (user.isAdmin() && !admin) {
            if (userId.equals(actingUserId)) {
                throw new BadRequestException("You cannot remove your own admin role");
            }
            if (repository.countByAdminTrue() <= 1) {
                throw new BadRequestException("The last admin cannot be demoted");
            }
        }
        user.update(newUsername, displayName.strip(), admin);
        return user;
    }

    /** Sets a new password and signs the user out of every device. */
    @Transactional
    public void resetPassword(final UUID userId, final String newPassword) {
        final User user = getUser(userId);
        user.changePassword(passwordEncoder.encode(newPassword));
        tokens.deleteAllByUserId(userId);
    }

    @Transactional(readOnly = true)
    public List<User> listUsers() {
        return repository.findAllByOrderByUsernameAsc();
    }

    @Transactional(readOnly = true)
    public User getUser(final UUID id) {
        return repository.findById(id).orElseThrow(() -> new NotFoundException("User not found"));
    }

    @Transactional
    public User createUser(final String username, final String password, final String displayName, final boolean admin) {
        if (repository.existsByUsername(username)) {
            throw new ConflictException("Username already taken");
        }
        final User user = User.builder()
                .id(UUID.randomUUID())
                .username(username)
                .passwordHash(passwordEncoder.encode(password))
                .displayName(displayName)
                .admin(admin)
                .createdAt(Timestamps.now(clock))
                .build();
        return repository.save(user);
    }

    /** Sets a new password and signs the user out of every device except the one that asked ({@code tokenId}). */
    @Transactional
    public void changePassword(final UUID userId, final UUID tokenId, final String currentPassword, final String newPassword) {
        final User user = getUser(userId);
        if (!passwordEncoder.matches(currentPassword, user.getPasswordHash())) {
            throw new BadRequestException("Current password is wrong");
        }
        user.changePassword(passwordEncoder.encode(newPassword));
        tokens.deleteAllByUserIdExcept(userId, tokenId);
    }

    @Transactional(readOnly = true)
    public boolean hasUsers() {
        return repository.count() > 0;
    }
}
