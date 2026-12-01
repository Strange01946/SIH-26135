package in.gov.sih.sih26135.dto.auth;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.util.UUID;

public final class PasswordReset {
  private PasswordReset() {}

  public record Request(@NotBlank @Size(max = 255) String usernameOrEmail) {}

  public record Verify(@NotNull UUID challengeId,
      @NotBlank @Pattern(regexp = "[0-9]{6}", message = "Enter a six-digit code")
      @Schema(accessMode = Schema.AccessMode.WRITE_ONLY) String code) {}

  public record Complete(@NotBlank @Size(max = 100) @Schema(accessMode = Schema.AccessMode.WRITE_ONLY) String verificationToken,
      @NotBlank @Size(min = 8, max = 100) @Schema(accessMode = Schema.AccessMode.WRITE_ONLY) String newPassword,
      @NotBlank @Size(min = 8, max = 100) @Schema(accessMode = Schema.AccessMode.WRITE_ONLY) String confirmPassword) {}

  public record Challenge(UUID challengeId, int expiresInSeconds, int resendAfterSeconds) {}

  public record Verification(String verificationToken, int expiresInSeconds) {}
}
