package in.gov.sih.sih26135.controller;

import in.gov.sih.sih26135.response.ApiResponse;
import in.gov.sih.sih26135.service.TraineeProfileSharingService;
import in.gov.sih.sih26135.service.TraineeProfileSharingService.SharedProfileCard;
import in.gov.sih.sih26135.service.TraineeProfileSharingService.ProfileShareEditor;
import in.gov.sih.sih26135.service.TraineeProfileSharingService.ProfileSharePreferences;
import in.gov.sih.sih26135.service.TraineeProfileSharingService.ProfileSharePublication;
import io.swagger.v3.oas.annotations.security.SecurityRequirements;
import jakarta.validation.Valid;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class TraineeProfileSharingController {
  private static final String OWN_PROFILE_SHARE = "/api/v1/trainees/me/profile-share";
  public static final String SHARED_PROFILE_LOOKUP = "/api/v1/public/trainee-profile/resolve";
  private final TraineeProfileSharingService profiles;

  public TraineeProfileSharingController(TraineeProfileSharingService profiles) {
    this.profiles = profiles;
  }

  @GetMapping(OWN_PROFILE_SHARE)
  @PreAuthorize("hasRole('trainee')")
  public ResponseEntity<ApiResponse<ProfileShareEditor>> myProfileShare() {
    return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(ApiResponse.ok(profiles.editor()));
  }

  @PutMapping(OWN_PROFILE_SHARE)
  @PreAuthorize("hasRole('trainee')")
  public ResponseEntity<ApiResponse<ProfileSharePublication>> publishProfileShare(@Valid @RequestBody ProfileSharePreferences input) {
    return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(ApiResponse.ok(profiles.publish(input)));
  }

  @DeleteMapping(OWN_PROFILE_SHARE)
  @PreAuthorize("hasRole('trainee')")
  public ResponseEntity<Void> revokeProfileShare() {
    profiles.revoke();
    return ResponseEntity.noContent().cacheControl(CacheControl.noStore()).build();
  }

  // The share token travels in the request body so it stays out of paths and access logs.
  @PostMapping(SHARED_PROFILE_LOOKUP)
  @SecurityRequirements
  public ResponseEntity<ApiResponse<SharedProfileCard>> resolveSharedProfile(@RequestBody ShareLookup input) {
    var card = profiles.sharedCard(input.token());
    var response = ResponseEntity.status(card.isPresent() ? HttpStatus.OK : HttpStatus.NOT_FOUND)
        .cacheControl(CacheControl.noStore()).header("X-Robots-Tag", "noindex, nofollow, noarchive");
    return card.isPresent() ? response.body(ApiResponse.ok(card.get())) : response.build();
  }

  public record ShareLookup(String token) {}
}
