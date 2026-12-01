package in.gov.sih.sih26135.dto.employer;

import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.PastOrPresent;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.PositiveOrZero;
import jakarta.validation.constraints.Size;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;

public final class Recruitment {
  private Recruitment() {}

  public record RoundInput(@NotBlank @Size(max = 120) String name,
                           @NotBlank @Size(max = 2000) String description) {}
  public record Round(int number, String name, String description) {}
  public record Vacancy(long id, String title, String description, String employer, String jobRole,
                        String engagement, String qualification, String degreeName, String state, String district,
                        int openings, BigDecimal minPay, BigDecimal maxPay, String payFrequency, String currency,
                        LocalDate closesOn, String stage, int currentRound, boolean canApply, List<Round> rounds,
                        List<EmployerPortal.VacancySkill> skills) {}
  public record Profile(String name, String email, String phone, String education, boolean sharingConsent,
                        boolean processingConsent, List<String> missing, List<Training> trainings, List<WorkHistory> employmentHistory) {}
  public record Training(long id, String label, LocalDate completedOn) {}
  public record Apply(@Size(max = 200) String degreeName, @Positive Long enrollmentId, @Positive Long invitationId) {}
  public record TrainingLink(@Positive Long enrollmentId) {}
  public record Availability(@NotNull Boolean openToWork) {}
  public record WorkHistory(String role, String employer, String location, LocalDate startDate, LocalDate endDate, boolean selfReported) {}
  public record Match(long traineeId, String name, String education, BigDecimal matchPercent, int matchedSkills,
                      int requiredSkills, int assessedMatches, int certificateCount, BigDecimal bestScore,
                      String invitationStatus, List<WorkHistory> employmentHistory) {}
  public record Invitation(long id, Vacancy vacancy, String status, Instant invitedAt) {}

  public enum Outcome { PASSED, REJECTED, NO_SHOW, WITHDRAWN }
  public record ResultInput(@NotNull Outcome outcome, @Size(max = 2000) String message) {}
  public record RoundResult(int round, String name, String outcome, String message) {}

  public record Application(long id, long postingId, String vacancy, String employer, String status, LocalDate appliedOn,
                            int currentRound, List<RoundResult> results, Offer offer, Long enrollmentId, Long employmentId,
                            String name, String email, String phone, String education, String degreeName, String resumeName,
                            boolean canReview, boolean documentsVerified, List<WorkHistory> employmentHistory) {}
  public record Workspace(Vacancy vacancy, List<Application> candidates) {}

  public record OfferInput(@NotNull @PositiveOrZero @Digits(integer = 10, fraction = 2) BigDecimal pay,
                            @NotNull @Positive Long payFrequencyId, @NotNull LocalDate expectedJoining,
                            @NotNull Instant deadline, @Size(max = 2000) String message) {}
  public record Offer(BigDecimal pay, String payFrequency, LocalDate expectedJoining, Instant deadline,
                      Instant acceptedAt, String message, String filename) {}
  public enum OfferDecision { ACCEPT, DECLINE }
  public record OfferResponse(@NotNull OfferDecision decision) {}
  public record Joining(@NotNull @PastOrPresent LocalDate actualJoining) {}
  public record VacancyEdit(@NotBlank @Size(max = 200) String title, @NotBlank @Size(max = 8000) String description,
                            LocalDate closingDate) {}
  public record Document(String filename, byte[] content) {}
  public record Counts(long applications, long offers, long accepted, long joined, long expired, List<RoundCount> rounds) {}
  public record RoundCount(String name, long passed, long rejected, long withdrawn, long noShow) {}
}
