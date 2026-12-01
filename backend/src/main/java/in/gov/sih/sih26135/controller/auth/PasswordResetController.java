package in.gov.sih.sih26135.controller.auth;

import in.gov.sih.sih26135.dto.auth.PasswordReset;
import in.gov.sih.sih26135.response.ApiResponse;
import in.gov.sih.sih26135.service.auth.PasswordResetService;
import in.gov.sih.sih26135.service.auth.RegistrationEmailVerification;
import io.swagger.v3.oas.annotations.Operation;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/auth/password-reset")
public class PasswordResetController {
  private final PasswordResetService passwords;
  private final RegistrationEmailVerification otp;

  public PasswordResetController(PasswordResetService passwords, RegistrationEmailVerification otp) {
    this.passwords = passwords;
    this.otp = otp;
  }

  @PostMapping("/request")
  @Operation(summary = "Request a password reset email")
  public ResponseEntity<ApiResponse<PasswordReset.Challenge>> request(@Valid @RequestBody PasswordReset.Request input,
      HttpServletRequest request) {
    return ResponseEntity.accepted().cacheControl(CacheControl.noStore())
        .body(ApiResponse.ok(passwords.request(input, request.getRemoteAddr())));
  }

  @PostMapping("/verify")
  @Operation(summary = "Verify a password reset code")
  public ResponseEntity<ApiResponse<PasswordReset.Verification>> verify(@Valid @RequestBody PasswordReset.Verify input) {
    return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(ApiResponse.ok(otp.verifyReset(input)));
  }

  @PostMapping("/complete")
  @Operation(summary = "Save a new password using the verified email proof")
  public ResponseEntity<Void> complete(@Valid @RequestBody PasswordReset.Complete input) {
    passwords.reset(input);
    return ResponseEntity.noContent().cacheControl(CacheControl.noStore()).build();
  }
}
