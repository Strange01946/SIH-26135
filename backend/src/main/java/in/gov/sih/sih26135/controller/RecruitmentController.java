package in.gov.sih.sih26135.controller;

import in.gov.sih.sih26135.dto.employer.Recruitment;
import in.gov.sih.sih26135.response.ApiResponse;
import in.gov.sih.sih26135.response.PagedResponse;
import in.gov.sih.sih26135.service.employer.RecruitmentService;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;
import java.nio.charset.StandardCharsets;
import java.util.List;
import org.springframework.http.CacheControl;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RequestPart;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

@RestController
@Validated
@RequestMapping("/api/v1/recruitment")
@SecurityRequirement(name = "bearerAuth")
public class RecruitmentController {
  private static final String TRAINEE = "hasAuthority('ROLE_trainee')";
  private static final String EMPLOYER = EmployerPortalController.VACANCY_ACCESS;
  private final RecruitmentService recruitment;

  public RecruitmentController(RecruitmentService recruitment) {
    this.recruitment = recruitment;
  }

  @GetMapping("/vacancies")
  @PreAuthorize(TRAINEE)
  public ApiResponse<PagedResponse<Recruitment.Vacancy>> findRecruitmentVacancies(
      @RequestParam(defaultValue = "") @Size(max = 120) String search,
      @RequestParam(defaultValue = "0") @Min(0) int page, @RequestParam(defaultValue = "10") @Min(1) @Max(50) int size) {
    return ApiResponse.ok(recruitment.vacancies(search, page, size));
  }

  @GetMapping("/profile")
  @PreAuthorize(TRAINEE)
  public ApiResponse<Recruitment.Profile> recruitmentApplicationProfile() {
    return ApiResponse.ok(recruitment.profile());
  }

  @GetMapping("/open-to-work")
  @PreAuthorize(TRAINEE)
  public ApiResponse<Recruitment.Availability> recruitmentAvailability() {
    return ApiResponse.ok(recruitment.availability());
  }

  @PutMapping("/open-to-work")
  @PreAuthorize(TRAINEE)
  public ApiResponse<Recruitment.Availability> saveRecruitmentAvailability(@Valid @RequestBody Recruitment.Availability input) {
    return ApiResponse.ok(recruitment.setAvailability(input));
  }

  @GetMapping("/invitations")
  @PreAuthorize(TRAINEE)
  public ApiResponse<List<Recruitment.Invitation>> myRecruitmentInvitations() {
    return ApiResponse.ok(recruitment.invitations());
  }

  @PostMapping("/invitations/{id}/decline")
  @PreAuthorize(TRAINEE)
  @ResponseStatus(HttpStatus.NO_CONTENT)
  public void declineRecruitmentInvitation(@PathVariable @Positive long id) {
    recruitment.declineInvitation(id);
  }

  @GetMapping("/applications")
  @PreAuthorize(TRAINEE)
  public ApiResponse<List<Recruitment.Application>> myRecruitmentApplications() {
    return ApiResponse.ok(recruitment.myApplications());
  }

  @PostMapping(value = "/vacancies/{posting}/applications", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
  @PreAuthorize(TRAINEE)
  @ResponseStatus(HttpStatus.CREATED)
  public ApiResponse<Long> applyForRecruitmentVacancy(@PathVariable @Positive long posting,
      @Valid @RequestPart("application") Recruitment.Apply input,
      @RequestPart(value = "resume", required = false) MultipartFile resume) {
    return ApiResponse.ok(recruitment.apply(posting, input, resume));
  }

  @PostMapping("/vacancies/{posting}/applications/{application}/response")
  @PreAuthorize(TRAINEE)
  @ResponseStatus(HttpStatus.NO_CONTENT)
  public void respondToRecruitmentOffer(@PathVariable @Positive long posting, @PathVariable @Positive long application,
      @Valid @RequestBody Recruitment.OfferResponse input) {
    recruitment.respond(posting, application, input);
  }

  @PutMapping("/vacancies/{posting}/applications/{application}/training")
  @PreAuthorize(TRAINEE)
  @ResponseStatus(HttpStatus.NO_CONTENT)
  public void linkRecruitmentTraining(@PathVariable @Positive long posting, @PathVariable @Positive long application,
      @Valid @RequestBody Recruitment.TrainingLink input) {
    recruitment.training(posting, application, input);
  }

  @GetMapping("/vacancies/{posting}/applications/{application}/letter")
  @PreAuthorize(TRAINEE)
  public ResponseEntity<byte[]> downloadRecruitmentOfferLetter(@PathVariable @Positive long posting,
      @PathVariable @Positive long application) {
    return download(recruitment.document(posting, application, false));
  }

  @GetMapping("/employer/vacancies/{posting}")
  @PreAuthorize(EMPLOYER)
  public ApiResponse<Recruitment.Workspace> employerRecruitmentWorkspace(@PathVariable @Positive long posting,
      @RequestParam(required = false) @Min(0) @Max(12) Integer round) {
    return ApiResponse.ok(recruitment.workspace(posting, round));
  }

  @GetMapping("/employer/vacancies/{posting}/matches")
  @PreAuthorize(EMPLOYER)
  public ResponseEntity<ApiResponse<List<Recruitment.Match>>> recruitmentMatches(@PathVariable @Positive long posting) {
    return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(ApiResponse.ok(recruitment.shortlist(posting)));
  }

  @PostMapping("/employer/vacancies/{posting}/invitations/{trainee}")
  @PreAuthorize(EMPLOYER)
  @ResponseStatus(HttpStatus.NO_CONTENT)
  public void inviteRecruitmentCandidate(@PathVariable @Positive long posting, @PathVariable @Positive long trainee) {
    recruitment.invite(posting, trainee);
  }

  @PutMapping("/employer/vacancies/{posting}")
  @PreAuthorize(EMPLOYER)
  @ResponseStatus(HttpStatus.NO_CONTENT)
  public void editRecruitmentVacancy(@PathVariable @Positive long posting, @Valid @RequestBody Recruitment.VacancyEdit input) {
    recruitment.edit(posting, input);
  }

  @PostMapping("/employer/vacancies/{posting}/intake")
  @PreAuthorize(EMPLOYER)
  @ResponseStatus(HttpStatus.NO_CONTENT)
  public void setRecruitmentIntake(@PathVariable @Positive long posting, @RequestParam boolean paused) {
    recruitment.pause(posting, paused);
  }

  @PostMapping("/employer/vacancies/{posting}/close")
  @PreAuthorize(EMPLOYER)
  @ResponseStatus(HttpStatus.NO_CONTENT)
  public void closeRecruitmentVacancy(@PathVariable @Positive long posting) {
    recruitment.close(posting);
  }

  @PostMapping("/employer/vacancies/{posting}/advance")
  @PreAuthorize(EMPLOYER)
  @ResponseStatus(HttpStatus.NO_CONTENT)
  public void advanceRecruitmentRound(@PathVariable @Positive long posting, @RequestParam @Min(0) @Max(12) int round) {
    recruitment.advance(posting, round);
  }

  @PutMapping("/employer/vacancies/{posting}/applications/{application}/rounds/{round}")
  @PreAuthorize(EMPLOYER)
  @ResponseStatus(HttpStatus.NO_CONTENT)
  public void recordRecruitmentRoundResult(@PathVariable @Positive long posting, @PathVariable @Positive long application,
      @PathVariable @Min(1) @Max(12) int round, @Valid @RequestBody Recruitment.ResultInput input) {
    recruitment.result(posting, application, round, input);
  }

  @PostMapping(value = "/employer/vacancies/{posting}/applications/{application}/offer",
      consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
  @PreAuthorize(EMPLOYER)
  @ResponseStatus(HttpStatus.NO_CONTENT)
  public void sendRecruitmentOffer(@PathVariable @Positive long posting, @PathVariable @Positive long application,
      @Valid @RequestPart("offer") Recruitment.OfferInput input, @RequestPart("letter") MultipartFile letter) {
    recruitment.offer(posting, application, input, letter);
  }

  @PostMapping("/employer/vacancies/{posting}/applications/{application}/join")
  @PreAuthorize(EMPLOYER + " and hasAuthority('employment.manage')")
  @ResponseStatus(HttpStatus.NO_CONTENT)
  public void recordRecruitmentJoining(@PathVariable @Positive long posting, @PathVariable @Positive long application,
      @Valid @RequestBody Recruitment.Joining input) {
    recruitment.joining(posting, application, input);
  }

  @PostMapping("/employer/vacancies/{posting}/applications/{application}/did-not-join")
  @PreAuthorize(EMPLOYER)
  @ResponseStatus(HttpStatus.NO_CONTENT)
  public void recordRecruitmentNoShow(@PathVariable @Positive long posting, @PathVariable @Positive long application) {
    recruitment.didNotJoin(posting, application);
  }

  @GetMapping("/employer/vacancies/{posting}/applications/{application}/resume")
  @PreAuthorize(EMPLOYER)
  public ResponseEntity<byte[]> downloadRecruitmentResume(@PathVariable @Positive long posting,
      @PathVariable @Positive long application) {
    return download(recruitment.document(posting, application, true));
  }

  private static ResponseEntity<byte[]> download(Recruitment.Document file) {
    return ResponseEntity.ok().contentType(MediaType.APPLICATION_PDF).cacheControl(CacheControl.noStore())
        .header("X-Content-Type-Options", "nosniff")
        .header(HttpHeaders.CONTENT_DISPOSITION, ContentDisposition.attachment().filename(file.filename(), StandardCharsets.UTF_8).build().toString())
        .body(file.content());
  }
}
