package net.objecthunter.smegshots.sharing;

import java.util.List;

import net.objecthunter.smegshots.auth.AuthenticatedUser;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** Users any signed-in user may pick as a partner. */
@RestController
@RequestMapping("/api/v1/users")
public class UserDirectoryController {

    private final SharingService sharingService;

    public UserDirectoryController(final SharingService sharingService) {
        this.sharingService = sharingService;
    }

    @GetMapping
    public List<UserSummaryDto> list(@AuthenticationPrincipal final AuthenticatedUser user) {
        return sharingService.directory(user.id());
    }
}
