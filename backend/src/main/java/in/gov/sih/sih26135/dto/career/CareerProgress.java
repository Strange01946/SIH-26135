package in.gov.sih.sih26135.dto.career;

import com.fasterxml.jackson.annotation.JsonInclude;
import in.gov.sih.sih26135.dto.response.EmploymentExitEventResponse;
import in.gov.sih.sih26135.dto.response.TraineeUnemploymentEventResponse;
import in.gov.sih.sih26135.dto.trainee.TraineeSurvey;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

public final class CareerProgress {
  private CareerProgress() {}

  public record Candidate(long id, String registrationNumber, String name, String statusCode, String status, boolean documentsVerified) {}
  public record DirectoryCandidate(Candidate candidate, String state, String district) {}

  public record Employment(long id, String number, String employer, String role, LocalDate startDate,
                           LocalDate endDate, String status, String verificationStatus) {}

  @JsonInclude(JsonInclude.Include.NON_NULL)
  public record CandidateHistory(Candidate candidate, List<Employment> employments,
                                 List<EmploymentExitEventResponse> exitEvents,
                                 List<TraineeUnemploymentEventResponse> unemploymentEvents,
                                 TraineeSurvey.CareerUpdate reportedUpdate) {}

  public enum RetentionStatus { NOT_YET_DUE, RETAINED, ENDED_BEFORE_MILESTONE }
  public record RetentionMilestone(int months, LocalDate dueOn, RetentionStatus status) {}
  public record Wage(LocalDate date, BigDecimal amount, String currency, String frequency, String verificationStatus,
                     Integer observationMonth, boolean startingWage) {}
  public record EmploymentRetention(Employment employment, LocalDate asOf, List<RetentionMilestone> milestones,
                                    List<Wage> wages) {}

  public record Reference(long id, String name) {}
  public record ExitOptions(List<Reference> unemploymentReasons, List<Reference> exitReasons) {}

  public record ReportUnemploymentRequest(@NotNull @Positive Long unemploymentReasonId,
                                          @Size(max = 500) String remarks) {}
}
