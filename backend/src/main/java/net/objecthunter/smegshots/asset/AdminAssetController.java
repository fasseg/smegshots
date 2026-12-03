package net.objecthunter.smegshots.asset;

import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/admin/assets")
public class AdminAssetController {

    private final CaptureDateService captureDates;

    public AdminAssetController(final CaptureDateService captureDates) {
        this.captureDates = captureDates;
    }

    /** Re-reads capture dates of all uploads of all users in the background. */
    @PostMapping("/reread-dates")
    public ResponseEntity<Void> rereadDates() {
        captureDates.requestUploadReread();
        return ResponseEntity.accepted().build();
    }
}
