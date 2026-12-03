package net.objecthunter.smegshots.library;

import java.util.List;
import java.util.UUID;

import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/admin/libraries")
public class AdminLibraryController {

    private final LibraryService libraryService;

    public AdminLibraryController(final LibraryService libraryService) {
        this.libraryService = libraryService;
    }

    @GetMapping
    public List<LibraryDto> list() {
        return libraryService.list();
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public LibraryDto create(@Valid @RequestBody final CreateLibraryRequest request) {
        final LibraryDto created = libraryService.create(request.ownerId(), request.name(), request.path());
        libraryService.requestScan(created.id());
        return created;
    }

    @DeleteMapping("/{id}")
    public ResponseEntity<Void> delete(@PathVariable final UUID id) {
        libraryService.delete(id);
        return ResponseEntity.noContent().build();
    }

    @GetMapping("/{id}/issues")
    public List<ScanIssueDto> issues(@PathVariable final UUID id) {
        return libraryService.issues(id);
    }

    @PostMapping("/{id}/scan")
    public ResponseEntity<Void> scan(@PathVariable final UUID id) {
        libraryService.requestScan(id);
        return ResponseEntity.accepted().build();
    }

    /** Re-reads capture dates of the library's assets in the background, after any running scan. */
    @PostMapping("/{id}/reread-dates")
    public ResponseEntity<Void> rereadDates(@PathVariable final UUID id) {
        libraryService.requestRereadDates(id);
        return ResponseEntity.accepted().build();
    }
}
