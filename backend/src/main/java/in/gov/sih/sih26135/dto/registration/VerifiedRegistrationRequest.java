package in.gov.sih.sih26135.dto.registration;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public abstract class VerifiedRegistrationRequest {
  @NotBlank(message = "Verify your account email before registering")
  @Size(max = 100)
  @Schema(accessMode = Schema.AccessMode.WRITE_ONLY)
  private String emailVerificationToken;

  public String getEmailVerificationToken() { return emailVerificationToken; }
  public void setEmailVerificationToken(String token) { emailVerificationToken = token; }
}
