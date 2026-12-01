package in.gov.sih.sih26135.service.employer;

import in.gov.sih.sih26135.dto.employer.Recruitment;
import in.gov.sih.sih26135.exception.BadRequestException;
import in.gov.sih.sih26135.exception.ConflictException;
import in.gov.sih.sih26135.exception.ResourceNotFoundException;
import in.gov.sih.sih26135.response.PagedResponse;
import in.gov.sih.sih26135.security.WorkflowSecurityScopeValidator;
import in.gov.sih.sih26135.service.AuditLogService;
import in.gov.sih.sih26135.service.KeywordSearch;
import in.gov.sih.sih26135.service.TraineeConsentService;
import in.gov.sih.sih26135.service.TraineeDocumentService;
import in.gov.sih.sih26135.service.TraineeEmploymentService;
import java.io.IOException;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;

@Service
@Transactional(readOnly = true, isolation = Isolation.READ_COMMITTED)
public class RecruitmentService {
  private static final int PDF_LIMIT = 5 * 1024 * 1024;
  private static final ZoneId INDIA = ZoneId.of("Asia/Kolkata");
  private static final String OPEN = """
      r.stage='INTAKE' AND life.status_code='ACTIVE' AND s.status_code='OPEN'
      AND p.posted_date<=? AND (p.closing_date IS NULL OR p.closing_date>=?)
      """;
  private static final String POSTINGS = """
      FROM job_recruitments r JOIN job_postings p USING(job_posting_id)
      JOIN employers e USING(employer_id) JOIN ref_lifecycle_status life ON life.lifecycle_status_id=e.lifecycle_status_id
      JOIN job_roles j USING(job_role_id) JOIN ref_engagement_type et USING(engagement_type_id)
      JOIN ref_job_posting_status s USING(job_posting_status_id)
      JOIN districts d ON d.district_id=p.district_id JOIN states st ON st.state_id=p.state_id
      LEFT JOIN ref_qualification_level q ON q.qualification_level_id=p.qualification_level_id
      LEFT JOIN ref_education_level el ON el.education_level_id=r.education_level_id
      LEFT JOIN ref_salary_frequency f ON f.salary_frequency_id=p.salary_frequency_id
      WHERE p.deleted_at IS NULL AND e.deleted_at IS NULL
      """;
  private static final String APPLICATIONS = """
      SELECT a.job_application_id,a.job_posting_id,p.posting_title,e.employer_name,
        CASE WHEN x.status='OFFERED' AND o.deadline_utc<=UTC_TIMESTAMP() THEN 'OFFER_EXPIRED' ELSE x.status END AS status,
        a.applied_date,a.trainee_id, a.enrollment_id,x.employment_id,r.current_round,
        x.candidate_name,x.email,x.phone,x.education,x.degree_name,x.resume_name,
        o.pay,f.frequency_name,o.expected_joining_date,o.deadline_utc,o.accepted_at_utc,o.message,o.letter_name,%s AS documents_verified
      FROM recruitment_applications x JOIN job_applications a USING(job_application_id)
      JOIN job_postings p USING(job_posting_id) JOIN job_recruitments r USING(job_posting_id)
      JOIN employers e ON e.employer_id=p.employer_id
      LEFT JOIN job_recruitment_offers o USING(job_application_id)
      LEFT JOIN ref_salary_frequency f ON f.salary_frequency_id=o.salary_frequency_id
      WHERE p.deleted_at IS NULL
      """.formatted(TraineeDocumentService.badgeSql("a.trainee_id"));

  private final JdbcTemplate jdbc;
  private final WorkflowSecurityScopeValidator scope;
  private final EmployerPortalService employers;
  private final TraineeConsentService consent;
  private final TraineeEmploymentService traineeEmployment;
  private final AuditLogService audit;
  private final JobPostingSkills postingSkills;
  private final RecruitmentDiscovery discovery;

  public RecruitmentService(JdbcTemplate jdbc, WorkflowSecurityScopeValidator scope, EmployerPortalService employers,
      TraineeConsentService consent, TraineeEmploymentService traineeEmployment, AuditLogService audit, JobPostingSkills postingSkills,
      RecruitmentDiscovery discovery) {
    this.jdbc = jdbc;
    this.scope = scope;
    this.employers = employers;
    this.consent = consent;
    this.traineeEmployment = traineeEmployment;
    this.audit = audit;
    this.postingSkills = postingSkills;
    this.discovery = discovery;
  }

  public Recruitment.Availability availability() {
    return new Recruitment.Availability(discovery.available(trainee()));
  }

  @Transactional(isolation = Isolation.READ_COMMITTED)
  public Recruitment.Availability setAvailability(Recruitment.Availability input) {
    long trainee = trainee();
    if (input.openToWork() && !canShare(trainee)) {
      throw new AccessDeniedException("Grant data processing and employer sharing consent to appear in job shortlists.");
    }
    discovery.setAvailable(trainee, input.openToWork());
    return input;
  }

  public List<Recruitment.Match> shortlist(long posting) {
    owned(posting, false);
    return vacancy(posting).canApply() ? discovery.shortlist(posting, null) : List.of();
  }

  @Transactional(isolation = Isolation.READ_COMMITTED)
  public void invite(long posting, long trainee) {
    owned(posting, true);
    if (!vacancy(posting).canApply()) throw new ConflictException("This vacancy is no longer accepting applications.", "JOB_INTAKE_CLOSED");
    discovery.invite(posting, trainee);
  }

  public List<Recruitment.Invitation> invitations() {
    return discovery.inbox(trainee()).stream().map(item -> new Recruitment.Invitation(
        item.id(), vacancy(item.posting()), item.status(), item.invitedAt())).toList();
  }

  @Transactional(isolation = Isolation.READ_COMMITTED)
  public void declineInvitation(long id) {
    discovery.decline(id, trainee());
  }

  public PagedResponse<Recruitment.Vacancy> vacancies(String search, int page, int size) {
    trainee();
    var today = today();
    var pageable = PageRequest.of(page, size);
    var options = jdbc.query("""
        SELECT p.job_posting_id,CONCAT_WS(' ',p.posting_title,p.description,j.job_role_name,e.employer_name,
          d.district_name,st.state_name,r.degree_name,
        """ + JobPostingSkills.SEARCH_TERMS + """
        )
        """ + POSTINGS + " AND " + OPEN + " ORDER BY p.posted_date DESC,p.job_posting_id DESC",
        (rs, row) -> new SearchRow(rs.getLong(1), rs.getString(2)), today, today);
    var keywords = new KeywordSearch(search);
    var matches = keywords.isEmpty() ? options : keywords.rank(options, SearchRow::terms);
    var rows = matches.stream().skip(pageable.getOffset()).limit(size).map(row -> vacancy(row.id())).toList();
    return PagedResponse.of(new PageImpl<>(rows, pageable, matches.size()));
  }

  private Recruitment.Vacancy vacancy(long posting) {
    var rounds = jdbc.query("""
        SELECT round_number,round_name,description FROM job_selection_rounds WHERE job_posting_id=? ORDER BY round_number
        """, (rs, row) -> new Recruitment.Round(rs.getInt(1), rs.getString(2), rs.getString(3)), posting);
    var skills = postingSkills.forPosting(posting);
    return jdbc.query("""
        SELECT p.job_posting_id,p.posting_title,p.description,e.employer_name,j.job_role_name,et.type_name,
          COALESCE(el.education_name,q.level_name),r.degree_name,st.state_name,d.district_name,p.vacancies,p.min_salary,p.max_salary,f.frequency_name,
          p.currency_code,p.closing_date,r.stage,r.current_round,(
        """ + OPEN + ") " + POSTINGS + " AND p.job_posting_id=?",
        (rs, row) -> new Recruitment.Vacancy(rs.getLong(1), rs.getString(2), rs.getString(3), rs.getString(4),
            rs.getString(5), rs.getString(6), rs.getString(7), rs.getString(8), rs.getString(9), rs.getString(10),
            rs.getInt(11), rs.getBigDecimal(12), rs.getBigDecimal(13), rs.getString(14), rs.getString(15),
            rs.getObject(16, LocalDate.class), rs.getString(17), rs.getInt(18), rs.getBoolean(19), rounds, skills),
        today(), today(), posting).stream().findFirst().orElseThrow(RecruitmentService::missingVacancy);
  }

  public Recruitment.Profile profile() {
    return profile(trainee());
  }

  private Recruitment.Profile profile(long trainee) {
    var trainings = traineeEmployment.options(trainee).completedTraining().stream()
        .filter(training -> !training.completedOn().isAfter(today()))
        .map(training -> new Recruitment.Training(training.id(),
            training.name() + (training.batchCode() == null ? "" : " · " + training.batchCode()), training.completedOn())).toList();
    boolean sharing = consent.hasActiveConsent(trainee, "EMPLOYER_SHARING");
    boolean processing = consent.hasActiveConsent(trainee, "DATA_PROCESSING");
    return jdbc.queryForObject("""
        SELECT CONCAT_WS(' ',t.first_name,t.middle_name,t.last_name),COALESCE(NULLIF(t.email,''),u.email),
          t.phone,el.education_name FROM trainees t JOIN users u USING(user_id)
        LEFT JOIN ref_education_level el USING(education_level_id) WHERE t.trainee_id=?
        """, (rs, row) -> {
      var missing = new java.util.ArrayList<String>();
      if (rs.getString(2) == null || rs.getString(2).isBlank()) missing.add("Email");
      if (rs.getString(4) == null) missing.add("Education level");
      return new Recruitment.Profile(rs.getString(1), rs.getString(2), rs.getString(3), rs.getString(4),
          sharing, processing, missing, trainings, discovery.history(trainee));
    }, trainee);
  }

  @Transactional(isolation = Isolation.READ_COMMITTED)
  public long apply(long posting, Recruitment.Apply input, MultipartFile resume) {
    long trainee = trainee();
    posting(posting, null, true);
    var vacancy = vacancy(posting);
    if (!vacancy.canApply()) {
      throw new ConflictException("This vacancy is no longer accepting applications.", "JOB_INTAKE_CLOSED");
    }
    var profile = profile(trainee);
    if (!profile.sharingConsent() || !profile.processingConsent()) {
      throw new AccessDeniedException("Grant data processing and employer sharing consent to apply.");
    }
    if (!profile.missing().isEmpty()) {
      throw new BadRequestException("Complete your profile before applying: " + String.join(", ", profile.missing()),
          "APPLICATION_PROFILE_INCOMPLETE");
    }
    if (vacancy.degreeName() != null && clean(input.degreeName()) == null) {
      throw new BadRequestException("Enter the degree you hold so the employer can review it.", "APPLICATION_DEGREE_REQUIRED");
    }
    if (exists("SELECT EXISTS(SELECT 1 FROM job_applications WHERE job_posting_id=? AND trainee_id=?)", posting, trainee)) {
      throw new ConflictException("You already applied for this vacancy.", "ALREADY_APPLIED");
    }
    if (input.invitationId() != null) discovery.requirePending(input.invitationId(), posting, trainee);
    checkTraining(trainee, input.enrollmentId(), today());
    var document = resume == null ? null : pdf(resume);
    jdbc.update("""
        INSERT INTO job_applications(trainee_id,enrollment_id,job_posting_id,application_status_id,applied_date)
        SELECT ?,?,?,application_status_id,? FROM ref_application_status WHERE status_code='APPLIED'
        """, trainee, input.enrollmentId(), posting, today());
    long id = jdbc.queryForObject("SELECT LAST_INSERT_ID()", Long.class);
    jdbc.update("""
        INSERT INTO recruitment_applications(job_application_id,candidate_name,email,phone,education,degree_name,resume_name,resume_pdf)
        VALUES (?,?,?,?,?,?,?,?)
        """, id, profile.name(), profile.email(), profile.phone(), profile.education(), clean(input.degreeName()),
        document == null ? null : document.filename(), document == null ? null : document.content());
    audit(id, "Application submitted", "APPLIED");
    discovery.applicationSubmitted(posting, trainee);
    return id;
  }

  public List<Recruitment.Application> myApplications() {
    return applications(" AND a.trainee_id=? ORDER BY a.job_application_id DESC", false, null, trainee());
  }

  public Recruitment.Workspace workspace(long posting, Integer round) {
    var target = owned(posting, false);
    var vacancy = vacancy(posting);
    int selected = round == null ? target.round() : round;
    if (selected > target.round()) throw new BadRequestException("That round has not started.", "ROUND_NOT_STARTED");
    var candidates = selected <= 1
        ? applications(" AND a.job_posting_id=? ORDER BY a.job_application_id", true, target, posting)
        : applications("""
            AND a.job_posting_id=? AND EXISTS(SELECT 1 FROM job_round_outcomes previous
              WHERE previous.job_application_id=a.job_application_id AND previous.round_number=? AND previous.outcome='PASSED')
            ORDER BY a.job_application_id
            """, true, target, posting, selected - 1);
    return new Recruitment.Workspace(vacancy, candidates);
  }

  private List<Recruitment.Application> applications(String filter, boolean employer, Posting posting, Object... args) {
    return jdbc.query(APPLICATIONS + filter, (rs, row) -> {
      long id = rs.getLong("job_application_id");
      long trainee = rs.getLong("trainee_id");
      boolean showProfile = employer && canShare(trainee);
      var results = results(id);
      String status = rs.getString("status");
      var deadline = instant(rs, "deadline_utc");
      var offer = deadline == null ? null : new Recruitment.Offer(rs.getBigDecimal("pay"), rs.getString("frequency_name"),
          rs.getObject("expected_joining_date", LocalDate.class), deadline, instant(rs, "accepted_at_utc"),
          rs.getString("message"), rs.getString("letter_name"));
      int current = switch (status) {
        case "APPLIED" -> 0;
        case "REJECTED", "NO_SHOW", "WITHDRAWN" -> results.isEmpty() ? 0 : results.get(results.size() - 1).round();
        default -> rs.getInt("current_round");
      };
      return new Recruitment.Application(id, rs.getLong("job_posting_id"), rs.getString("posting_title"),
          rs.getString("employer_name"), status, rs.getObject("applied_date", LocalDate.class), current, results, offer,
          rs.getObject("enrollment_id", Long.class), rs.getObject("employment_id", Long.class),
          showProfile ? rs.getString("candidate_name") : null, showProfile ? rs.getString("email") : null,
          showProfile ? rs.getString("phone") : null, showProfile ? rs.getString("education") : null,
          showProfile ? rs.getString("degree_name") : null, !employer || showProfile ? rs.getString("resume_name") : null,
          employer && posting != null && posting.stage().equals("SELECTION") && status.equals("IN_REVIEW"),
          showProfile && rs.getBoolean("documents_verified"), showProfile ? discovery.history(trainee) : List.of());
    }, args);
  }

  private boolean canShare(long trainee) {
    return consent.hasActiveConsent(trainee, "EMPLOYER_SHARING") && consent.hasActiveConsent(trainee, "DATA_PROCESSING");
  }

  private List<Recruitment.RoundResult> results(long application) {
    return jdbc.query("""
        SELECT x.round_number,r.round_name,x.outcome,x.message FROM job_round_outcomes x
        JOIN job_applications a USING(job_application_id)
        JOIN job_selection_rounds r ON r.job_posting_id=a.job_posting_id AND r.round_number=x.round_number
        WHERE x.job_application_id=? ORDER BY x.round_number
        """, (rs, row) -> new Recruitment.RoundResult(rs.getInt(1), rs.getString(2), rs.getString(3), rs.getString(4)), application);
  }

  @Transactional(isolation = Isolation.READ_COMMITTED)
  public void edit(long posting, Recruitment.VacancyEdit input) {
    var target = owned(posting, true);
    requireIntake(target);
    if (exists("SELECT EXISTS(SELECT 1 FROM job_applications WHERE job_posting_id=?)", posting)) {
      throw new ConflictException("The vacancy details are fixed once a trainee applies.", "VACANCY_HAS_APPLICANTS");
    }
    if (input.closingDate() != null && input.closingDate().isBefore(today())) {
      throw new BadRequestException("Choose today or a later closing date.", "INVALID_CLOSING_DATE");
    }
    jdbc.update("UPDATE job_postings SET posting_title=?,description=?,closing_date=? WHERE job_posting_id=?",
        input.title().strip(), input.description().strip(), input.closingDate(), posting);
  }

  @Transactional(isolation = Isolation.READ_COMMITTED)
  public void pause(long posting, boolean pause) {
    var target = owned(posting, true);
    requireIntake(target);
    if (!pause && target.closingDate() != null && target.closingDate().isBefore(today())) {
      throw new ConflictException("The application deadline has passed.", "JOB_INTAKE_CLOSED");
    }
    stage(posting, pause ? "PAUSED" : "INTAKE", 0, pause ? "ON_HOLD" : "OPEN");
  }

  @Transactional(isolation = Isolation.READ_COMMITTED)
  public void close(long posting) {
    var target = owned(posting, true);
    if (target.stage().equals("CLOSED")) return;
    if (exists("""
        SELECT EXISTS(SELECT 1 FROM recruitment_applications x JOIN job_applications a USING(job_application_id)
          LEFT JOIN job_recruitment_offers o USING(job_application_id)
          WHERE a.job_posting_id=? AND (x.status='OFFER_ACCEPTED' OR (x.status='OFFERED' AND o.deadline_utc>UTC_TIMESTAMP())))
        """, posting)) {
      throw new ConflictException("Resolve the active offers before closing this vacancy.", "VACANCY_HAS_ACTIVE_OFFERS");
    }
    jdbc.update("""
        UPDATE recruitment_applications x JOIN job_applications a USING(job_application_id)
        JOIN ref_application_status s ON s.status_code='WITHDRAWN'
        SET x.status='CANCELLED',a.application_status_id=s.application_status_id
        WHERE a.job_posting_id=? AND x.status IN ('APPLIED','IN_REVIEW','SELECTED')
        """, posting);
    stage(posting, "CLOSED", target.round(), "CLOSED");
  }

  @Transactional(isolation = Isolation.READ_COMMITTED)
  public void advance(long posting, int expectedRound) {
    var target = owned(posting, true);
    if (target.round() != expectedRound) {
      throw new ConflictException("The active round changed. Refresh the selection workspace.", "STALE_SELECTION_ROUND");
    }
    if (target.stage().equals("INTAKE") || target.stage().equals("PAUSED")) {
      if (!exists("SELECT EXISTS(SELECT 1 FROM job_applications a JOIN recruitment_applications x USING(job_application_id)"
          + " WHERE a.job_posting_id=? AND x.status='APPLIED')", posting)) {
        throw new ConflictException("Wait for at least one application before starting selection.", "NO_APPLICANTS");
      }
      jdbc.update("""
          UPDATE recruitment_applications x JOIN job_applications a USING(job_application_id)
          SET x.status='IN_REVIEW' WHERE a.job_posting_id=? AND x.status='APPLIED'
          """, posting);
      stage(posting, "SELECTION", 1, "CLOSED");
      return;
    }
    if (!target.stage().equals("SELECTION")) throw new ConflictException("There is no round to advance.", "ROUND_NOT_ACTIVE");
    if (exists("""
        SELECT EXISTS(SELECT 1 FROM recruitment_applications x JOIN job_applications a USING(job_application_id)
          LEFT JOIN job_round_outcomes o ON o.job_application_id=a.job_application_id AND o.round_number=?
          WHERE a.job_posting_id=? AND x.status='IN_REVIEW' AND o.outcome IS NULL)
        """, target.round(), posting)) {
      throw new ConflictException("Record an outcome for every candidate in this round first.", "ROUND_RESULTS_INCOMPLETE");
    }
    if (exists("SELECT EXISTS(SELECT 1 FROM job_selection_rounds WHERE job_posting_id=? AND round_number=?)",
        posting, target.round() + 1)) {
      stage(posting, "SELECTION", target.round() + 1, "CLOSED");
      return;
    }
    jdbc.update("""
        UPDATE recruitment_applications x JOIN job_applications a USING(job_application_id)
        JOIN ref_application_status s ON s.status_code='SELECTED'
        SET x.status='SELECTED',a.application_status_id=s.application_status_id
        WHERE a.job_posting_id=? AND x.status='IN_REVIEW'
        """, posting);
    stage(posting, "OFFERING", target.round(), "CLOSED");
  }

  @Transactional(isolation = Isolation.READ_COMMITTED)
  public void result(long posting, long application, int round, Recruitment.ResultInput input) {
    var target = owned(posting, true);
    var candidate = candidate(posting, application, null);
    if (!target.stage().equals("SELECTION") || target.round() != round || !candidate.status().equals("IN_REVIEW")) {
      throw new ConflictException("The candidate is outside this active round.", "ROUND_NOT_ACTIVE");
    }
    if (input.outcome() == Recruitment.Outcome.PASSED
        && (!consent.hasActiveConsent(candidate.trainee(), "EMPLOYER_SHARING")
          || !consent.hasActiveConsent(candidate.trainee(), "DATA_PROCESSING"))) {
      throw new AccessDeniedException("The trainee needs active consent to continue in recruitment.");
    }
    jdbc.update("""
        INSERT INTO job_round_outcomes(job_application_id,round_number,outcome,message) VALUES (?,?,?,?)
        ON DUPLICATE KEY UPDATE outcome=VALUES(outcome),message=VALUES(message)
        """, application, round, input.outcome().name(), clean(input.message()));
    if (input.outcome() != Recruitment.Outcome.PASSED) {
      status(application, input.outcome().name(), input.outcome() == Recruitment.Outcome.REJECTED ? "REJECTED" : "WITHDRAWN");
    }
    audit(application, "Selection round " + round + " outcome saved", input.outcome().name());
  }

  @Transactional(isolation = Isolation.READ_COMMITTED)
  public void offer(long posting, long application, Recruitment.OfferInput input, MultipartFile letter) {
    var target = owned(posting, true);
    var candidate = candidate(posting, application, null);
    if (!target.stage().equals("OFFERING") || !candidate.status().equals("SELECTED")) {
      throw new ConflictException("An offer requires final selection.", "CANDIDATE_NOT_SELECTED");
    }
    if (!consent.hasActiveConsent(candidate.trainee(), "EMPLOYER_SHARING")
        || !consent.hasActiveConsent(candidate.trainee(), "DATA_PROCESSING")) {
      throw new AccessDeniedException("The trainee needs active consent to receive an offer.");
    }
    Instant deadline = input.deadline().truncatedTo(ChronoUnit.SECONDS);
    if (!deadline.isAfter(Instant.now()) || input.expectedJoining().isBefore(deadline.atZone(INDIA).toLocalDate())) {
      throw new BadRequestException("Choose a future acceptance deadline on or before the expected joining date.",
          "INVALID_OFFER_DEADLINE");
    }
    if (!exists("SELECT EXISTS(SELECT 1 FROM ref_salary_frequency WHERE salary_frequency_id=?)", input.payFrequencyId())) {
      throw new BadRequestException("Choose a valid pay frequency.", "INVALID_PAY_FREQUENCY");
    }
    long reserved = jdbc.queryForObject("""
        SELECT COUNT(*) FROM job_recruitment_offers o JOIN recruitment_applications x USING(job_application_id)
        JOIN job_applications a USING(job_application_id) WHERE a.job_posting_id=?
        AND (x.status IN ('OFFER_ACCEPTED','JOINED') OR (x.status='OFFERED' AND o.deadline_utc>UTC_TIMESTAMP()))
        """, Long.class, posting);
    if (reserved >= target.capacity()) throw new ConflictException("Every opening is filled or reserved by a live offer.", "JOB_CAPACITY_REACHED");
    var file = pdf(letter);
    jdbc.update("""
        INSERT INTO job_recruitment_offers(job_application_id,pay,salary_frequency_id,expected_joining_date,
          deadline_utc,message,letter_name,letter_pdf) VALUES (?,?,?,?,?,?,?,?)
        """, application, input.pay(), input.payFrequencyId(), input.expectedJoining(),
        LocalDateTime.ofInstant(deadline, ZoneOffset.UTC), clean(input.message()), file.filename(), file.content());
    status(application, "OFFERED", "OFFERED");
    audit(application, "Offer sent", "OFFERED");
  }

  @Transactional(isolation = Isolation.READ_COMMITTED)
  public void respond(long posting, long application, Recruitment.OfferResponse input) {
    long trainee = trainee();
    posting(posting, null, true);
    var candidate = candidate(posting, application, trainee);
    if (!candidate.status().equals("OFFERED")) {
      throw new ConflictException("This offer is no longer open for a response.", "OFFER_NOT_OPEN");
    }
    if (input.decision() == Recruitment.OfferDecision.ACCEPT) {
      int updated = jdbc.update("""
          UPDATE job_recruitment_offers SET accepted_at_utc=UTC_TIMESTAMP()
          WHERE job_application_id=? AND deadline_utc>UTC_TIMESTAMP()
          """, application);
      if (updated == 0) throw new ConflictException("The offer deadline has passed.", "OFFER_NOT_OPEN");
      status(application, "OFFER_ACCEPTED", "SELECTED");
      audit(application, "Offer accepted", "OFFER_ACCEPTED");
    } else {
      status(application, "OFFER_DECLINED", "WITHDRAWN");
      audit(application, "Offer declined", "OFFER_DECLINED");
    }
  }

  @Transactional(isolation = Isolation.READ_COMMITTED)
  public void training(long posting, long application, Recruitment.TrainingLink input) {
    long trainee = trainee();
    posting(posting, null, true);
    var candidate = candidate(posting, application, trainee);
    if (!List.of("APPLIED", "IN_REVIEW", "SELECTED", "OFFERED", "OFFER_ACCEPTED", "JOINED").contains(candidate.status())) {
      throw new ConflictException("This application no longer accepts training updates.", "APPLICATION_CLOSED");
    }
    if (candidate.status().equals("JOINED")) {
      if (candidate.enrollment() != null || input.enrollmentId() == null) {
        throw new ConflictException("A joined job can be linked to a completed training once.", "TRAINING_ALREADY_LINKED");
      }
      employers.linkRecruitmentTraining(application, candidate.employment(), trainee, input.enrollmentId());
    } else {
      checkTraining(trainee, input.enrollmentId(), today());
    }
    jdbc.update("UPDATE job_applications SET enrollment_id=? WHERE job_application_id=?", input.enrollmentId(), application);
  }

  @Transactional(isolation = Isolation.READ_COMMITTED)
  public void joining(long posting, long application, Recruitment.Joining input) {
    var target = owned(posting, true);
    var candidate = candidate(posting, application, null);
    if (!candidate.status().equals("OFFER_ACCEPTED")) {
      throw new ConflictException("Joining requires an accepted offer.", "OFFER_NOT_ACCEPTED");
    }
    if (input.actualJoining().isAfter(today()) || input.actualJoining().isBefore(target.posted())) {
      throw new BadRequestException("Enter an actual joining date between the posting date and today.", "INVALID_JOINING_DATE");
    }
    checkTraining(candidate.trainee(), candidate.enrollment(), input.actualJoining());
    long employment = employers.recordRecruitmentJoining(posting, application, candidate.trainee(), candidate.enrollment(),
        input.actualJoining());
    jdbc.update("UPDATE recruitment_applications SET employment_id=? WHERE job_application_id=?", employment, application);
    status(application, "JOINED", "SELECTED");
    audit(application, "Actual joining recorded", "JOINED");
    if (jdbc.queryForObject("""
        SELECT COUNT(*) FROM recruitment_applications x JOIN job_applications a USING(job_application_id)
        WHERE a.job_posting_id=? AND x.status='JOINED'
        """, Long.class, posting) >= target.capacity()) {
      stage(posting, "CLOSED", target.round(), "FILLED");
      jdbc.update("""
          UPDATE recruitment_applications x JOIN job_applications a USING(job_application_id)
          JOIN ref_application_status s ON s.status_code='REJECTED'
          SET x.status='CANCELLED',a.application_status_id=s.application_status_id
          WHERE a.job_posting_id=? AND x.status='SELECTED'
          """, posting);
    }
  }

  @Transactional(isolation = Isolation.READ_COMMITTED)
  public void didNotJoin(long posting, long application) {
    owned(posting, true);
    var candidate = candidate(posting, application, null);
    if (!candidate.status().equals("OFFER_ACCEPTED") || !exists("""
        SELECT EXISTS(SELECT 1 FROM job_recruitment_offers WHERE job_application_id=? AND expected_joining_date<=?)
        """, application, today())) {
      throw new ConflictException("A no-show can be recorded once the expected joining date arrives.", "JOINING_NOT_DUE");
    }
    status(application, "DID_NOT_JOIN", "WITHDRAWN");
    audit(application, "Candidate did not join", "DID_NOT_JOIN");
  }

  public Recruitment.Document document(long posting, long application, boolean forEmployer) {
    Long trainee = forEmployer ? null : trainee();
    if (forEmployer) owned(posting, false);
    var candidate = candidate(posting, application, trainee);
    if (forEmployer && (!consent.hasActiveConsent(candidate.trainee(), "EMPLOYER_SHARING")
        || !consent.hasActiveConsent(candidate.trainee(), "DATA_PROCESSING"))) {
      throw new AccessDeniedException("The trainee has restricted application sharing.");
    }
    String sql = forEmployer ? "SELECT resume_name,resume_pdf FROM recruitment_applications"
        : "SELECT letter_name,letter_pdf FROM job_recruitment_offers";
    return jdbc.query(sql + " WHERE job_application_id=?", (rs, row) ->
        new Recruitment.Document(rs.getString(1), rs.getBytes(2)), application).stream()
        .filter(file -> file.content() != null).findFirst()
        .orElseThrow(() -> new ResourceNotFoundException("This application document is unavailable."));
  }

  private Posting owned(long id, boolean lock) {
    return posting(id, employers.requireActiveEmployer(), lock);
  }

  private Posting posting(long id, Long employer, boolean lock) {
    return jdbc.query("""
        SELECT r.stage,r.current_round,p.vacancies,p.posted_date,p.closing_date FROM job_postings p
        JOIN job_recruitments r USING(job_posting_id) WHERE p.job_posting_id=? AND p.deleted_at IS NULL
          AND (? IS NULL OR p.employer_id=?)
        """ + (lock ? " FOR UPDATE OF p" : ""), (rs, row) -> new Posting(rs.getString(1), rs.getInt(2), rs.getInt(3),
        rs.getObject(4, LocalDate.class), rs.getObject(5, LocalDate.class)), id, employer, employer)
        .stream().findFirst().orElseThrow(RecruitmentService::missingVacancy);
  }

  private Candidate candidate(long posting, long application, Long trainee) {
    return jdbc.query("""
        SELECT a.trainee_id,a.enrollment_id,x.employment_id,
          CASE WHEN x.status='OFFERED' AND o.deadline_utc<=UTC_TIMESTAMP() THEN 'OFFER_EXPIRED' ELSE x.status END
        FROM job_applications a JOIN recruitment_applications x USING(job_application_id)
        LEFT JOIN job_recruitment_offers o USING(job_application_id)
        WHERE a.job_posting_id=? AND a.job_application_id=? AND (? IS NULL OR a.trainee_id=?)
        """, (rs, row) -> new Candidate(rs.getLong(1), rs.getObject(2, Long.class), rs.getObject(3, Long.class), rs.getString(4)),
        posting, application, trainee, trainee).stream().findFirst()
        .orElseThrow(() -> new ResourceNotFoundException("Application not found."));
  }

  private void status(long application, String status, String legacyStatus) {
    jdbc.update("""
        UPDATE recruitment_applications x JOIN job_applications a USING(job_application_id)
        JOIN ref_application_status s ON s.status_code=?
        SET x.status=?,a.application_status_id=s.application_status_id WHERE a.job_application_id=?
        """, legacyStatus, status, application);
  }

  private void stage(long posting, String stage, int round, String postingStatus) {
    jdbc.update("""
        UPDATE job_recruitments r JOIN job_postings p USING(job_posting_id)
        JOIN ref_job_posting_status s ON s.status_code=?
        SET r.stage=?,r.current_round=?,p.job_posting_status_id=s.job_posting_status_id WHERE p.job_posting_id=?
        """, postingStatus, stage, round, posting);
  }

  private void requireIntake(Posting target) {
    if (!target.stage().equals("INTAKE") && !target.stage().equals("PAUSED")) {
      throw new ConflictException("Selection has already started or the vacancy is closed.", "JOB_INTAKE_CLOSED");
    }
  }

  private long trainee() {
    return scope.resolveAuthenticatedTrainee().filter(row -> row.getDeletedAt() == null).orElseThrow(
        () -> new AccessDeniedException("Your account needs an active trainee profile.")).getId();
  }

  private void checkTraining(long trainee, Long enrollment, LocalDate cutoff) {
    if (enrollment != null && traineeEmployment.options(trainee).completedTraining().stream()
        .noneMatch(training -> training.id() == enrollment && !training.completedOn().isAfter(cutoff))) {
      throw new BadRequestException("Choose your own training completed by the relevant date.", "INVALID_EMPLOYMENT_ENROLLMENT");
    }
  }

  private boolean exists(String query, Object... args) {
    return Boolean.TRUE.equals(jdbc.queryForObject(query, Boolean.class, args));
  }

  private void audit(long application, String description, String status) {
    audit.recordStateChange(status.equals("APPLIED") ? "CREATE" : "UPDATE", "JobApplication", application,
        description, null, Map.of("status", status), List.of());
  }

  private static Recruitment.Document pdf(MultipartFile file) {
    if (file == null || file.isEmpty() || file.getSize() > PDF_LIMIT) {
      throw new BadRequestException("Select a PDF up to 5 MB.", "INVALID_RECRUITMENT_FILE");
    }
    String name = Objects.toString(file.getOriginalFilename(), "").replace('\\', '/');
    name = name.substring(name.lastIndexOf('/') + 1).replaceAll("[\\p{Cntrl}]", "");
    try (var stream = file.getInputStream()) {
      var body = stream.readNBytes(PDF_LIMIT + 1);
      if (!name.toLowerCase(Locale.ROOT).endsWith(".pdf") || name.length() > 200 || body.length <= 5
          || body.length > PDF_LIMIT || !new String(body, 0, 5, java.nio.charset.StandardCharsets.US_ASCII).equals("%PDF-")) {
        throw new BadRequestException("Select a valid PDF up to 5 MB with a filename of up to 200 characters.",
            "INVALID_RECRUITMENT_FILE");
      }
      return new Recruitment.Document(name, body);
    } catch (IOException e) {
      throw new BadRequestException("The PDF could not be uploaded.", "RECRUITMENT_FILE_READ_FAILED");
    }
  }

  private static String clean(String text) {
    return text == null || text.isBlank() ? null : text.strip();
  }

  private static Instant instant(ResultSet rs, String field) throws SQLException {
    var value = rs.getObject(field, LocalDateTime.class);
    return value == null ? null : value.toInstant(ZoneOffset.UTC);
  }

  private static LocalDate today() {
    return LocalDate.now(INDIA);
  }

  private static ResourceNotFoundException missingVacancy() {
    return new ResourceNotFoundException("Vacancy not found.");
  }

  private record Posting(String stage, int round, int capacity, LocalDate posted, LocalDate closingDate) {}
  private record Candidate(long trainee, Long enrollment, Long employment, String status) {}
  private record SearchRow(long id, String terms) {}
}
