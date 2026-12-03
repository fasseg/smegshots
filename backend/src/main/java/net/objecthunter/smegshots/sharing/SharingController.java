package net.objecthunter.smegshots.sharing;

import java.util.List;
import java.util.UUID;

import net.objecthunter.smegshots.auth.AuthenticatedUser;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/** Managing partner shares: outgoing ones as owner, incoming ones as partner. */
@RestController
@RequestMapping("/api/v1/sharing")
public class SharingController {

    private final SharingService sharingService;

    public SharingController(final SharingService sharingService) {
        this.sharingService = sharingService;
    }

    @GetMapping("/partners")
    public List<OutgoingShareDto> partners(@AuthenticationPrincipal final AuthenticatedUser user) {
        return sharingService.outgoing(user.id());
    }

    /** 201 when newly granted, 200 when it already existed. */
    @PutMapping("/partners/{userId}")
    public ResponseEntity<OutgoingShareDto> grant(@AuthenticationPrincipal final AuthenticatedUser user, @PathVariable final UUID userId) {
        final SharingService.Grant grant = sharingService.grant(user.id(), userId);
        return ResponseEntity.status(grant.created() ? HttpStatus.CREATED : HttpStatus.OK).body(grant.share());
    }

    @DeleteMapping("/partners/{userId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void revoke(@AuthenticationPrincipal final AuthenticatedUser user, @PathVariable final UUID userId) {
        sharingService.revoke(user.id(), userId);
    }

    @GetMapping("/incoming")
    public List<IncomingShareDto> incoming(@AuthenticationPrincipal final AuthenticatedUser user) {
        return sharingService.incoming(user.id());
    }

    @PutMapping("/incoming/{ownerId}")
    public IncomingShareDto updateIncoming(
            @AuthenticationPrincipal final AuthenticatedUser user,
            @PathVariable final UUID ownerId,
            @Valid @RequestBody final IncomingShareRequest request) {
        return sharingService.setShowInTimeline(user.id(), ownerId, request.showInTimeline());
    }

    @DeleteMapping("/incoming/{ownerId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void leave(@AuthenticationPrincipal final AuthenticatedUser user, @PathVariable final UUID ownerId) {
        sharingService.leave(user.id(), ownerId);
    }
}
