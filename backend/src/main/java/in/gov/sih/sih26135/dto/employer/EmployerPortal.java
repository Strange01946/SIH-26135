package in.gov.sih.sih26135.dto.employer;

import in.gov.sih.sih26135.dto.employer.Recruitment.RoundInput;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.PastOrPresent;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.PositiveOrZero;
import jakarta.validation.constraints.Size;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

public final class EmployerPortal {
  private EmployerPortal() {}

  public record Reference(long id, String label, List<String> aliases) {
    public Reference(long id, String label) { this(id, label, List.of()); }
  }

  public record CompanyProfile(String companyName, String registrationNumber, String gstin, String contactPerson,
                               String contactEmail, String contactPhone, String state, String district,
                               String username, String accountEmail) {}

  public record References(String employerName, List<Reference> jobRoles, List<Reference> qualifications,
                           List<Reference> educationLevels,
                           List<Reference> districts, List<Reference> engagementTypes, List<Reference> payFrequencies,
                           List<Reference> skillLevels,
                           List<Reference> exitReasons, List<Reference> separationNatures) {}

  public record SkillTag(@NotNull @Positive Long skillId, @NotNull @Positive Long levelId) {}

  public record CustomSkill(@NotBlank @Size(max = 150) String name, @NotNull @Positive Long levelId) {}

  public record VacancyRequest(
      @NotBlank @Size(max = 200) String title,
      @Size(max = 8000) String description,
      @NotNull @Positive Long jobRoleId,
      @NotNull @Positive Long engagementTypeId,
      @Positive Long qualificationId,
      @Positive Long educationLevelId,
      @NotNull @Positive Long districtId,
      @NotNull @Positive @Max(65535) Integer vacancies,
      @NotNull @PositiveOrZero @Digits(integer = 10, fraction = 2) BigDecimal minimumPay,
      @NotNull @PositiveOrZero @Digits(integer = 10, fraction = 2) BigDecimal maximumPay,
      @NotNull @Positive Long payFrequencyId,
      LocalDate closingDate,
      @NotNull @Size(max = 20) List<@NotNull @Valid SkillTag> skills,
      @Size(max = 200) String degreeName,
      @Size(min = 1, max = 12) List<@NotNull @Valid RoundInput> rounds,
      @Size(max = 20) List<@NotNull @Valid CustomSkill> customSkills) {}

  public record VacancySkill(long id, String name, String level, boolean custom) {}

  public record RoleProfileInput(@NotEmpty @Size(max = 20) List<@NotNull @Valid SkillTag> skills) {}

  public record RoleProfileSkill(long skillId, String label, long levelId) {}

  public record RoleProfile(long jobRoleId, List<RoleProfileSkill> skills, List<RoleProfileSkill> catalogSkills) {}

  public record Vacancy(long id, String code, String title, String jobRole, String qualification,
                        String district, int vacancies, BigDecimal minimumPay, BigDecimal maximumPay,
                        String payFrequency, String currency, String status, LocalDate closesOn,
                        List<VacancySkill> skills, boolean recruitmentManaged) {}

  public record Placement(long id, String number, String candidateName, String course, Long jobRoleId,
                          String jobRole, String placementStatus, String joiningStatus, LocalDate offeredOn,
                          LocalDate joinedOn, BigDecimal offeredPay, Long payFrequencyId, String payFrequency,
                          String currency, Long employmentId, boolean canConfirm, boolean documentsVerified) {}

  public record ConfirmPlacementRequest(
      @NotNull @Positive Long jobRoleId,
      @NotNull @PastOrPresent LocalDate joiningDate,
      @NotNull @PositiveOrZero @Digits(integer = 10, fraction = 2) BigDecimal offeredPay,
      @NotNull @Positive Long payFrequencyId) {}

  public record PostedJobHire(@NotBlank @Size(max = 80) String registrationNumber,
                             @Size(max = 80) String enrollmentNumber,
                             @NotNull @PastOrPresent LocalDate joiningDate,
                             @NotNull @PositiveOrZero @Digits(integer = 10, fraction = 2) BigDecimal pay,
                             @NotNull @Positive Long payFrequencyId) {}

  public record Employment(long id, String candidate, String role, LocalDate startedOn, LocalDate endedOn,
                           String status, BigDecimal latestPay, String frequency, String currency, boolean canUpdate,
                           Long workStateId, Long workDistrictId, String workLocation, boolean documentsVerified) {}

  public record EmploymentTrainee(String name, boolean sharingEnabled, String registrationNumber, String education,
                                  String email, String phone, boolean documentsVerified) {}

  public enum EmploymentChangeType { PROMOTION, DEMOTION, ROLE_CHANGE, LOCATION_CHANGE }

  public record EmploymentChange(@NotNull EmploymentChangeType type, @NotNull @PastOrPresent LocalDate effectiveDate,
                                 @Size(max = 160) String jobTitle, @Positive Long stateId, @Positive Long districtId,
                                 @Size(max = 1000) String message) {}

  public record EmploymentPay(@NotNull @PastOrPresent LocalDate effectiveFrom,
                              @NotNull @PositiveOrZero @Digits(integer = 10, fraction = 2) BigDecimal pay,
                              @NotNull @Positive Long payFrequencyId) {}

  public record EmploymentExit(@NotNull @PastOrPresent LocalDate date, @NotNull @Positive Long reasonId,
                               @NotNull @Positive Long separationNatureId, @Size(max = 500) String notes) {}

}
