package net.objecthunter.smegshots.user;

import java.util.List;

import net.objecthunter.smegshots.auth.AuthenticatedUser;
import net.objecthunter.smegshots.library.ExternalLibraryRepository;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/me")
public class MeController {

    private final UserService userService;
    private final StatsService statsService;
    private final ExternalLibraryRepository libraries;

    public MeController(final UserService userService, final StatsService statsService, final ExternalLibraryRepository libraries) {
        this.userService = userService;
        this.statsService = statsService;
        this.libraries = libraries;
    }

    @GetMapping
    public MeDto me(@AuthenticationPrincipal final AuthenticatedUser user) {
        return MeDto.from(userService.getUser(user.id()));
    }

    @GetMapping("/stats")
    public StatsDto stats(@AuthenticationPrincipal final AuthenticatedUser user) {
        return statsService.forUser(user.id());
    }

    /** The caller's read-only libraries by name; cheap, unlike the stats. */
    @GetMapping("/libraries")
    public List<MyLibraryDto> libraries(@AuthenticationPrincipal final AuthenticatedUser user) {
        return libraries.findAllByOwnerIdOrderByNameAsc(user.id()).stream().map(MyLibraryDto::from).toList();
    }

    @PutMapping("/password")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void changePassword(
            @AuthenticationPrincipal final AuthenticatedUser user,
            @Valid @RequestBody final ChangePasswordRequest request) {
        userService.changePassword(user.id(), user.tokenId(), request.currentPassword(), request.newPassword());
    }

    /** Deprecated no-op for older apps; PINs are client-side now. Any body is ignored. */
    @Deprecated
    @PostMapping("/hidden/unlock")
    public MeDto unlockHidden(@AuthenticationPrincipal final AuthenticatedUser user) {
        return me(user);
    }

    /** Deprecated no-op for older apps. */
    @Deprecated
    @PostMapping("/hidden/lock")
    public MeDto lockHidden(@AuthenticationPrincipal final AuthenticatedUser user) {
        return me(user);
    }

    /** Deprecated no-op for older apps; any body is ignored. */
    @Deprecated
    @PutMapping("/hidden-pin")
    public MeDto changeHiddenPin(@AuthenticationPrincipal final AuthenticatedUser user) {
        return me(user);
    }
}
