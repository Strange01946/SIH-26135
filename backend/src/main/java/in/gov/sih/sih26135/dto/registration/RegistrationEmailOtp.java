package in.gov.sih.sih26135.dto.registration;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.util.UUID;

public final class RegistrationEmailOtp {
  private RegistrationEmailOtp() {}

  public enum Kind { TRAINEE, TRAINING_PROVIDER, EMPLOYER }

  public record Request(@NotBlank @Email @Size(max = 255) String email,
                        @NotBlank @Size(min = 3, max = 80) String username,
                        @NotNull Kind kind) {}

  public record Verify(@NotNull UUID challengeId, @NotBlank @Pattern(regexp = "[0-9]{6}",
      message = "Enter a six-digit code") String code) {}

  public record Challenge(UUID challengeId, int expiresInSeconds, int resendAfterSeconds) {}
  public record Verification(String verificationToken, int expiresInSeconds) {}
}
