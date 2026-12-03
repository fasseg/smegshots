package net.objecthunter.smegshots.edit;

import java.io.IOException;
import java.io.InputStream;
import java.util.UUID;

import net.objecthunter.smegshots.asset.AssetDto;
import net.objecthunter.smegshots.asset.FileResponses;
import net.objecthunter.smegshots.auth.AuthenticatedUser;
import org.springframework.core.io.Resource;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RequestPart;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

/** Photo edits: the recipe and rendered JPEG come from the client; /original always stays untouched. */
@RestController
@RequestMapping("/api/v1/assets/{id}/edit")
public class AssetEditController {

    private final AssetEditService editService;

    public AssetEditController(final AssetEditService editService) {
        this.editService = editService;
    }

    @GetMapping
    public AssetEditDto get(@AuthenticationPrincipal final AuthenticatedUser user, @PathVariable final UUID id) {
        return editService.get(user.id(), id);
    }

    @PutMapping(consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public AssetDto save(
            @AuthenticationPrincipal final AuthenticatedUser user,
            @PathVariable final UUID id,
            @RequestPart("recipe") final String recipe,
            @RequestPart("image") final MultipartFile image) throws IOException {
        try (InputStream content = image.getInputStream()) {
            return editService.save(user.id(), id, recipe, image.getSize(), content);
        }
    }

    @DeleteMapping
    public AssetDto revert(@AuthenticationPrincipal final AuthenticatedUser user, @PathVariable final UUID id) {
        return editService.revert(user.id(), id);
    }

    @GetMapping("/image")
    public ResponseEntity<Resource> image(
            @AuthenticationPrincipal final AuthenticatedUser user,
            @PathVariable final UUID id,
            @RequestParam(name = "v", required = false) final String version) {
        return FileResponses.file(editService.image(user.id(), id), version);
    }

    @GetMapping("/source")
    public ResponseEntity<Resource> source(@AuthenticationPrincipal final AuthenticatedUser user, @PathVariable final UUID id)
            throws IOException {
        return FileResponses.file(editService.source(user.id(), id), null);
    }
}
