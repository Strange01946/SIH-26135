package in.gov.sih.sih26135.service.employer;

import in.gov.sih.sih26135.service.KeywordSearch;

import in.gov.sih.sih26135.service.ActiveGeography;
import in.gov.sih.sih26135.config.cache.AnalyticsCacheEvictionService;

import in.gov.sih.sih26135.dto.employer.EmployerPortal;
import in.gov.sih.sih26135.dto.request.CreateEmploymentExitEventRequest;
import in.gov.sih.sih26135.dto.request.CreateEmploymentRecordRequest;
import in.gov.sih.sih26135.dto.request.CreateEmploymentVerificationEvidenceRequest;
import in.gov.sih.sih26135.dto.request.CreateEmploymentVerificationRequest;
import in.gov.sih.sih26135.dto.request.CreateJobPostingRequest;
import in.gov.sih.sih26135.dto.request.CreatePlacementRecordRequest;
import in.gov.sih.sih26135.dto.request.CreateSalaryHistoryRequest;
import in.gov.sih.sih26135.dto.request.CreateTraineeUnemploymentEventRequest;
import in.gov.sih.sih26135.dto.request.EmploymentExitAndUnemploymentRequest;
import in.gov.sih.sih26135.dto.request.PlacementToEmploymentTransitionRequest;
import in.gov.sih.sih26135.dto.request.RecordVerificationVerdictRequest;
import in.gov.sih.sih26135.dto.request.UpdateEmploymentRecordRequest;
import in.gov.sih.sih26135.dto.request.UpdatePlacementRecordRequest;
import in.gov.sih.sih26135.dto.response.PlacementToEmploymentTransitionResponse;
import in.gov.sih.sih26135.dto.response.JobPostingResponse;
import in.gov.sih.sih26135.exception.BadRequestException;
import in.gov.sih.sih26135.exception.ConflictException;
import in.gov.sih.sih26135.exception.ResourceNotFoundException;
import in.gov.sih.sih26135.response.PagedResponse;
import in.gov.sih.sih26135.security.WorkflowSecurityScopeValidator;
import in.gov.sih.sih26135.service.CandidateLifecycleOrchestratorService;
import in.gov.sih.sih26135.service.EmploymentRecordService;
import in.gov.sih.sih26135.service.EmploymentUpdatesService;
import in.gov.sih.sih26135.service.JobPostingService;
import in.gov.sih.sih26135.service.PlacementRecordService;
import in.gov.sih.sih26135.service.SalaryHistoryService;
import in.gov.sih.sih26135.service.TraineeConsentService;
import jakarta.persistence.EntityManager;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;

@Service
@Transactional(readOnly = true)
public class EmployerPortalService {
  private static final Set<String> CONFIRMABLE_PLACEMENTS = Set.of("OFFERED", "ACCEPTED", "JOINED");
  private static final String JOB_SELECT = """
      SELECT p.job_posting_id, p.posting_code, p.posting_title, j.job_role_name, COALESCE(el.education_name, q.level_name),
        d.district_name, p.vacancies, p.min_salary, p.max_salary, f.frequency_name, p.currency_code,
        s.status_code, p.closing_date, r.degree_name, r.stage
      FROM job_postings p JOIN job_roles j ON j.job_role_id = p.job_role_id
      JOIN districts d ON d.district_id = p.district_id
      JOIN ref_job_posting_status s ON s.job_posting_status_id = p.job_posting_status_id
      LEFT JOIN ref_qualification_level q ON q.qualification_level_id = p.qualification_level_id
      LEFT JOIN ref_salary_frequency f ON f.salary_frequency_id = p.salary_frequency_id
      LEFT JOIN job_recruitments r ON r.job_posting_id = p.job_posting_id
      LEFT JOIN ref_education_level el ON el.education_level_id = r.education_level_id
      WHERE p.employer_id = ? AND p.deleted_at IS NULL
      """;
  private static final String CASE_JOINS = """
      FROM employment_verification_requests r
      JOIN employment_records e ON e.employment_id = r.employment_id AND e.employer_id = r.employer_id
        AND e.trainee_id = r.trainee_id AND e.deleted_at IS NULL
      JOIN trainees t ON t.trainee_id = e.trainee_id AND t.deleted_at IS NULL
      JOIN ref_employment_verification_request_status rs
        ON rs.employment_verification_request_status_id = r.employment_verification_request_status_id
      """;
  private static final String CASE_SCOPE = CASE_JOINS + " WHERE r.employer_id = ? ";
  private static final String CASE_SELECT = """
      SELECT r.employment_verification_request_id, r.request_number, CONCAT_WS(' ', t.first_name, t.last_name),
        e.employment_number, COALESCE(NULLIF(TRIM(e.reported_job_title),''),j.job_role_name), e.start_date, e.end_date,
        e.starting_salary, f.frequency_name, e.currency_code,
        r.requested_at, r.due_at, rs.status_code, current_status.status_code, verdict_status.status_code,
        rs.is_open_flag AND v.employment_verification_id IS NULL, e.is_current,
        proof.employment_verification_evidence_id, proof.original_filename
      """ + CASE_JOINS + """
      JOIN ref_record_verification_status current_status ON current_status.record_verification_status_id = e.record_verification_status_id
      LEFT JOIN job_roles j ON j.job_role_id = e.job_role_id
      LEFT JOIN ref_salary_frequency f ON f.salary_frequency_id = e.salary_frequency_id
      LEFT JOIN employment_verifications v ON v.employment_verification_request_id = r.employment_verification_request_id
      LEFT JOIN ref_record_verification_status verdict_status ON verdict_status.record_verification_status_id = v.record_verification_status_id
      LEFT JOIN employment_verification_evidence proof ON proof.employment_verification_evidence_id = (
        SELECT MAX(x.employment_verification_evidence_id) FROM employment_verification_evidence x
        WHERE x.employment_verification_id = v.employment_verification_id AND x.document_reference_code LIKE 'EMP-%')
      WHERE r.employer_id = ?
      """;

  private final JdbcTemplate jdbc;
  private final WorkflowSecurityScopeValidator scope;
  private final JobPostingService jobs;
  private final PlacementRecordService placements;
  private final EmploymentRecordService employment;
  private final CandidateLifecycleOrchestratorService lifecycle;
  private final VerificationEvidenceFiles files;
  private final EntityManager entityManager;
  private final TraineeConsentService consent;
  private final SalaryHistoryService wages;
  private final AnalyticsCacheEvictionService analytics;
  private final EmploymentUpdatesService employmentUpdates;

  public EmployerPortalService(JdbcTemplate jdbc, WorkflowSecurityScopeValidator scope, JobPostingService jobs,
      PlacementRecordService placements, EmploymentRecordService employment,
      CandidateLifecycleOrchestratorService lifecycle, VerificationEvidenceFiles files, EntityManager entityManager,
      TraineeConsentService consent, SalaryHistoryService wages, AnalyticsCacheEvictionService analytics,
      EmploymentUpdatesService employmentUpdates) {
    this.jdbc = jdbc;
    this.scope = scope;
    this.jobs = jobs;
    this.placements = placements;
    this.employment = employment;
    this.lifecycle = lifecycle;
    this.files = files;
    this.entityManager = entityManager;
    this.consent = consent;
    this.wages = wages;
    this.analytics = analytics;
    this.employmentUpdates = employmentUpdates;
  }

  public EmployerPortal.References references() {
    Employer employer = employer();
    return new EmployerPortal.References(employer.name(),
        references("""
            SELECT j.job_role_id, j.job_role_name FROM job_roles j
            JOIN ref_lifecycle_status s ON s.lifecycle_status_id = j.lifecycle_status_id
            WHERE j.deleted_at IS NULL AND s.status_code = 'ACTIVE' ORDER BY j.job_role_name, j.job_role_id
            """),
        references("SELECT qualification_level_id, level_name FROM ref_qualification_level ORDER BY sort_order, level_name"),
        references("SELECT education_level_id, education_name FROM ref_education_level ORDER BY sort_order, education_level_id"),
        references("SELECT d.district_id, CONCAT(d.district_name, ' · ', s.state_name) " + ActiveGeography.DISTRICTS
            + " ORDER BY s.state_name, d.district_name"),
        references("SELECT engagement_type_id, type_name FROM ref_engagement_type WHERE requires_employer = 1 ORDER BY sort_order"),
        references("SELECT salary_frequency_id, frequency_name FROM ref_salary_frequency ORDER BY sort_order"),
        references("SELECT skill_level_id, level_name FROM skill_levels ORDER BY sort_order"),
        references("""
            SELECT employment_verification_rejection_reason_id, reason_name
            FROM ref_employment_verification_rejection_reason ORDER BY sort_order
            """),
        references("SELECT employment_exit_reason_id, reason_name FROM ref_employment_exit_reason ORDER BY sort_order"),
        references("SELECT separation_nature_id, nature_name FROM ref_separation_nature ORDER BY sort_order"));
  }

  public List<EmployerPortal.Reference> searchSkills(String search) {
    employer();
    var keywords = new KeywordSearch(search);
    String select = """
        SELECT sk.skill_id, sk.skill_name, sk.skill_code FROM skills sk
        JOIN ref_lifecycle_status s ON s.lifecycle_status_id = sk.lifecycle_status_id
        WHERE sk.deleted_at IS NULL AND s.status_code = 'ACTIVE'
        ORDER BY sk.skill_name, sk.skill_id
        """;
    if (keywords.isEmpty()) return references(select + " LIMIT 30");
    var skills = jdbc.query(select, (rs, row) -> new SkillSearchRow(
        new EmployerPortal.Reference(rs.getLong(1), rs.getString(2)), rs.getString(2) + " " + rs.getString(3)));
    return keywords.rank(skills, SkillSearchRow::terms).stream().limit(30).map(SkillSearchRow::reference).toList();
  }

  public PagedResponse<EmployerPortal.Vacancy> vacancies(int page, int size, String search) {
    long employerId = employer().id();
    var keywords = new KeywordSearch(search);
    if (keywords.isEmpty()) {
      return paged(JOB_SELECT, "SELECT COUNT(*) FROM job_postings WHERE employer_id = ? AND deleted_at IS NULL",
          "p.job_posting_id DESC", page, size, this::vacancy, employerId);
    }
    var candidates = jdbc.query("""
        SELECT p.job_posting_id, CONCAT_WS(' ',p.posting_title,j.job_role_name,p.posting_code,
          (SELECT GROUP_CONCAT(sk.skill_name SEPARATOR ' ') FROM job_posting_skills x
            JOIN skills sk USING (skill_id) WHERE x.job_posting_id=p.job_posting_id))
        FROM job_postings p JOIN job_roles j USING (job_role_id)
        WHERE p.employer_id=? AND p.deleted_at IS NULL ORDER BY p.job_posting_id DESC
        """, (rs, row) -> new VacancySearchRow(rs.getLong(1), rs.getString(2)), employerId);
    var matches = keywords.rank(candidates, VacancySearchRow::terms);
    var pageable = PageRequest.of(page, size);
    var ids = matches.stream().skip(pageable.getOffset()).limit(size).map(VacancySearchRow::id).toList();
    if (ids.isEmpty()) return PagedResponse.of(new PageImpl<>(List.of(), pageable, matches.size()));
    var placeholders = String.join(",", java.util.Collections.nCopies(ids.size(), "?"));
    var params = new java.util.ArrayList<Object>();
    params.add(employerId);
    params.addAll(ids);
    var byId = jdbc.query(JOB_SELECT + " AND p.job_posting_id IN (" + placeholders + ")", this::vacancy, params.toArray())
        .stream().collect(java.util.stream.Collectors.toMap(EmployerPortal.Vacancy::id, item -> item));
    return PagedResponse.of(new PageImpl<>(ids.stream().map(byId::get).filter(java.util.Objects::nonNull).toList(),
        pageable, matches.size()));
  }

  private record SkillSearchRow(EmployerPortal.Reference reference, String terms) {}
  private record VacancySearchRow(long id, String terms) {}

  @Transactional
  public EmployerPortal.Vacancy publish(EmployerPortal.VacancyRequest input) {
    Employer employer = employer();
    String degree = input.degreeName() == null || input.degreeName().isBlank() ? null : input.degreeName().strip();
    long selectedRequirements = java.util.stream.Stream.of(input.qualificationId(), input.educationLevelId(), degree)
        .filter(java.util.Objects::nonNull).count();
    if (selectedRequirements != 1) {
      throw new BadRequestException("Choose either an education level or a degree name.", "QUALIFICATION_CHOICE_REQUIRED");
    }
    if (input.rounds() == null && (degree != null || input.educationLevelId() != null)) {
      throw new BadRequestException("Add selection rounds for the vacancy.", "SELECTION_ROUNDS_REQUIRED");
    }
    if (input.educationLevelId() != null) {
      requiredReference("SELECT education_level_id FROM ref_education_level WHERE education_level_id=?",
          input.educationLevelId(), "Education level");
    }
    if (input.rounds() != null && (input.description() == null || input.description().isBlank())) {
      throw new BadRequestException("Add a job description.", "JOB_DESCRIPTION_REQUIRED");
    }
    activeJobRole(input.jobRoleId());
    long stateId = requiredReference("SELECT d.state_id " + ActiveGeography.DISTRICTS + " AND d.district_id = ?",
        input.districtId(), "Work district");
    requiredReference("SELECT engagement_type_id FROM ref_engagement_type WHERE requires_employer = 1 AND engagement_type_id = ?",
        input.engagementTypeId(), "Engagement type");
    validateSkills(input.skills());

    var request = new CreateJobPostingRequest(number("JOB"), input.title().strip(), input.jobRoleId(),
        input.engagementTypeId(), stateId, input.districtId(), LocalDate.now(),
        lookup("SELECT job_posting_status_id FROM ref_job_posting_status WHERE status_code = 'OPEN'"));
    request.setEmployerId(employer.id());
    request.setCreatedByUserId(employer.userId());
    request.setDescription(input.description());
    request.setQualificationLevelId(input.qualificationId());
    request.setVacancies(input.vacancies());
    request.setMinSalary(input.minimumPay());
    request.setMaxSalary(input.maximumPay());
    request.setSalaryFrequencyId(input.payFrequencyId());
    request.setCurrencyCode("INR");
    request.setClosingDate(input.closingDate());
    var job = jobs.createJobPosting(request);
    long mandatory = lookup("SELECT skill_importance_id FROM ref_skill_importance WHERE importance_code = 'MANDATORY'");
    jdbc.batchUpdate("""
        INSERT INTO job_posting_skills (job_posting_id, skill_id, required_skill_level_id, skill_importance_id)
        VALUES (?, ?, ?, ?)
        """, input.skills().stream().map(skill -> new Object[] {job.id(), skill.skillId(), skill.levelId(), mandatory}).toList());
    if (input.rounds() != null) {
      jdbc.update("INSERT INTO job_recruitments (job_posting_id, degree_name, education_level_id) VALUES (?,?,?)",
          job.id(), degree, input.educationLevelId());
      var rounds = new java.util.ArrayList<Object[]>();
      for (var round : input.rounds()) {
        rounds.add(new Object[]{job.id(), rounds.size() + 1, round.name().strip(), round.description().strip()});
      }
      jdbc.batchUpdate("""
          INSERT INTO job_selection_rounds (job_posting_id, round_number, round_name, description) VALUES (?,?,?,?)
          """, rounds);
    }
    return jdbc.queryForObject(JOB_SELECT + " AND p.job_posting_id = ?", this::vacancy, employer.id(), job.id());
  }

  public long requireActiveEmployer() {
    return employer().id();
  }

  public EmployerPortal.RoleProfile roleProfile(long roleId) {
    long employerId = requireActiveEmployer();
    activeJobRole(roleId);
    return roleProfile(employerId, roleId);
  }

  @Transactional(isolation = Isolation.READ_COMMITTED)
  public EmployerPortal.RoleProfile saveRoleProfile(long roleId, EmployerPortal.RoleProfileInput input) {
    long employerId = requireActiveEmployer();
    activeJobRole(roleId);
    validateSkills(input.skills());
    // The unique parent row serializes whole-profile replacements for this employer and role.
    jdbc.update("""
        INSERT INTO employer_role_profiles(employer_id,job_role_id) VALUES (?,?)
        ON DUPLICATE KEY UPDATE job_role_id=employer_role_profiles.job_role_id
        """, employerId, roleId);
    jdbc.update("DELETE FROM employer_role_profile_skills WHERE employer_id=? AND job_role_id=?", employerId, roleId);
    jdbc.batchUpdate("""
        INSERT INTO employer_role_profile_skills(employer_id,job_role_id,skill_id,required_skill_level_id)
        VALUES (?,?,?,?)
        """, input.skills().stream().map(skill -> new Object[] {employerId, roleId, skill.skillId(), skill.levelId()}).toList());
    return roleProfile(employerId, roleId);
  }

  @Transactional
  public void deleteRoleProfile(long roleId) {
    jdbc.update("DELETE FROM employer_role_profiles WHERE employer_id=? AND job_role_id=?", requireActiveEmployer(), roleId);
  }

  private EmployerPortal.RoleProfile roleProfile(long employerId, long roleId) {
    return new EmployerPortal.RoleProfile(roleId, jdbc.query("""
        SELECT s.skill_id,s.skill_name,x.required_skill_level_id
        FROM employer_role_profile_skills x JOIN skills s USING (skill_id)
        WHERE x.employer_id=? AND x.job_role_id=? AND s.deleted_at IS NULL AND s.lifecycle_status_id=1
        ORDER BY s.skill_name,s.skill_id
        """, (rs, row) -> new EmployerPortal.RoleProfileSkill(rs.getLong(1), rs.getString(2), rs.getLong(3)), employerId, roleId));
  }

  private void validateSkills(List<EmployerPortal.SkillTag> skills) {
    if (new HashSet<>(skills.stream().map(EmployerPortal.SkillTag::skillId).toList()).size() != skills.size()) {
      throw new BadRequestException("Each skill may be added once.", "DUPLICATE_JOB_SKILL");
    }
    for (var skill : skills) {
      requiredReference("""
          SELECT sk.skill_id FROM skills sk JOIN ref_lifecycle_status s ON s.lifecycle_status_id = sk.lifecycle_status_id
          WHERE sk.skill_id = ? AND sk.deleted_at IS NULL AND s.status_code = 'ACTIVE'
          """, skill.skillId(), "Skill");
      requiredReference("SELECT skill_level_id FROM skill_levels WHERE skill_level_id = ?", skill.levelId(), "Skill level");
    }
  }

  public PagedResponse<EmployerPortal.Placement> placements(int page, int size) {
    long employerId = employer().id();
    String joins = """
        FROM placement_records p JOIN trainees t ON t.trainee_id = p.trainee_id AND t.deleted_at IS NULL
        """;
    String filter = " WHERE p.employer_id = ? AND p.deleted_at IS NULL ";
    String sql = """
        SELECT p.placement_id, p.placement_number, CONCAT_WS(' ', t.first_name, t.last_name),
          c.course_name, p.job_role_id, j.job_role_name, ps.status_code, js.status_code, p.offer_date, p.actual_joining_date,
          p.offered_salary, p.salary_frequency_id, f.frequency_name, p.currency_code, e.employment_id
        """ + joins + """
        LEFT JOIN courses c ON c.course_id = p.course_id
        LEFT JOIN job_roles j ON j.job_role_id = p.job_role_id
        JOIN ref_placement_status ps ON ps.placement_status_id = p.placement_status_id
        JOIN ref_joining_status js ON js.joining_status_id = p.joining_status_id
        LEFT JOIN ref_salary_frequency f ON f.salary_frequency_id = p.salary_frequency_id
        LEFT JOIN employment_records e ON e.placement_id = p.placement_id AND e.employer_id = p.employer_id
        """ + filter;
    return paged(sql, "SELECT COUNT(*) " + joins + filter, "p.placement_id DESC", page, size, (rs, row) -> {
      String status = rs.getString(7);
      String joining = rs.getString(8);
      Long employmentId = rs.getObject(15, Long.class);
      return new EmployerPortal.Placement(rs.getLong(1), rs.getString(2), rs.getString(3), rs.getString(4),
          rs.getObject(5, Long.class), rs.getString(6), status, joining, rs.getObject(9, LocalDate.class),
          rs.getObject(10, LocalDate.class), rs.getBigDecimal(11), rs.getObject(12, Long.class), rs.getString(13),
          rs.getString(14), employmentId, employmentId == null && confirmable(status, joining));
    }, employerId);
  }

  @Transactional(isolation = Isolation.READ_COMMITTED)
  public PlacementToEmploymentTransitionResponse recordPostedJobHire(long postingId, EmployerPortal.PostedJobHire input) {
    var employer = employer();
    if (jdbc.queryForList("""
        SELECT job_posting_id FROM job_postings WHERE job_posting_id=? AND employer_id=? AND deleted_at IS NULL FOR UPDATE
        """, Long.class, postingId, employer.id()).isEmpty()) {
      throw new ResourceNotFoundException("Job posting for this employer was not found");
    }
    var posting = jobs.getJobPostingById(postingId);
    if (Boolean.TRUE.equals(jdbc.queryForObject("SELECT EXISTS (SELECT 1 FROM job_recruitments WHERE job_posting_id=?)",
        Boolean.class, postingId))) {
      throw new ConflictException("Record joining from the accepted offer.", "RECRUITMENT_OFFER_REQUIRED");
    }
    if (!"OPEN".equals(posting.jobPostingStatusCode())
        || (posting.closingDate() != null && posting.closingDate().isBefore(LocalDate.now(java.time.ZoneId.of("Asia/Kolkata"))))) {
      throw new ConflictException("This vacancy is closed.", "JOB_POSTING_CLOSED");
    }
    var joined = jdbc.queryForObject("""
        SELECT COUNT(*) FROM placement_records p JOIN ref_joining_status s USING (joining_status_id)
        WHERE p.job_posting_id=? AND p.deleted_at IS NULL AND s.is_joined_flag=1
        """, Long.class, postingId);
    if (joined >= posting.vacancies()) {
      throw new ConflictException("Every opening for this vacancy has been filled.", "JOB_CAPACITY_REACHED");
    }
    if (input.joiningDate().isBefore(posting.postedDate())) {
      throw new BadRequestException("Joining date must be on or after the posting date.", "JOIN_BEFORE_JOB_POSTING");
    }
    String enrollmentNumber = input.enrollmentNumber() == null || input.enrollmentNumber().isBlank()
        ? null : input.enrollmentNumber().strip();
    var matches = jdbc.query("""
        SELECT e.enrollment_id,e.trainee_id FROM training_enrollments e
        JOIN trainees t USING(trainee_id) JOIN ref_enrollment_status es USING(enrollment_status_id)
        LEFT JOIN training_batches b USING(batch_id)
        WHERE t.registration_number=? AND t.deleted_at IS NULL AND e.deleted_at IS NULL AND es.is_completed_flag=1
          AND COALESCE(e.actual_completion_date,b.end_date)<=?
          AND (? IS NULL OR e.enrollment_number=?) ORDER BY e.enrollment_id LIMIT 2
        """, (rs, row) -> new HireEnrollment(rs.getLong(1), rs.getLong(2)), input.registrationNumber().strip(),
        input.joiningDate(), enrollmentNumber, enrollmentNumber);
    if (matches.isEmpty() || !consent.hasActiveConsent(matches.get(0).traineeId(), "EMPLOYER_SHARING")) {
      throw new ResourceNotFoundException("No matching completed enrollment is available for employer sharing.");
    }
    if (matches.size() > 1) {
      throw new BadRequestException("Enter the candidate's training enrollment number to identify this hire.", "ENROLLMENT_NUMBER_REQUIRED");
    }
    var request = new CreatePlacementRecordRequest(number("PLC"), matches.get(0).enrollmentId(),
        posting.engagementTypeId(),
        lookup("SELECT placement_source_id FROM ref_placement_source WHERE source_code='JOB_PORTAL'"),
        lookup("SELECT placement_status_id FROM ref_placement_status WHERE status_code='OFFERED'"),
        lookup("SELECT joining_status_id FROM ref_joining_status WHERE status_code='JOINED'"),
        lookup("SELECT record_verification_status_id FROM ref_record_verification_status WHERE status_code='VERIFIED'"));
    request.setEmployerId(employer.id());
    request.setJobPostingId(postingId);
    request.setWorkStateId(posting.stateId());
    request.setWorkDistrictId(posting.districtId());
    request.setCurrencyCode(posting.currencyCode());
    request.setActualJoiningDate(input.joiningDate());
    var placement = placements.createPlacementRecord(request);
    return confirm(placement.id(), new EmployerPortal.ConfirmPlacementRequest(posting.jobRoleId(), input.joiningDate(),
        input.pay(), input.payFrequencyId()));
  }

  private record HireEnrollment(long enrollmentId, long traineeId) {}

  long recordRecruitmentJoining(long postingId, long application, long trainee, Long enrollment, LocalDate joined) {
    var owner = employer();
    var posting = jobs.getJobPostingById(postingId);
    var offer = acceptedOffer(application, joined);
    jdbc.queryForObject("SELECT trainee_id FROM trainees WHERE trainee_id=? FOR UPDATE", Long.class, trainee);
    var existing = jdbc.query("""
        SELECT j.employment_id,j.enrollment_id,
          j.employer_id IS NULL AND j.placement_id IS NULL
            AND src.source_code='TRAINEE_DECLARATION' AND v.status_code='SELF_REPORTED' AS editable_report,
          j.start_date=? AND TRIM(j.reported_employer_name)=? AS matches_joining
        FROM employment_records j
        JOIN ref_employment_info_source src USING(employment_info_source_id)
        JOIN ref_record_verification_status v USING(record_verification_status_id)
        WHERE j.trainee_id=? AND j.engagement_type_id=? AND j.is_current=1 AND j.deleted_at IS NULL
        FOR UPDATE OF j
        """, (rs, row) -> new ActiveJob(rs.getLong(1), rs.getObject(2, Long.class), rs.getBoolean(3), rs.getBoolean(4)),
        joined, owner.name(), trainee, posting.engagementTypeId()).stream().findFirst().orElse(null);
    if (existing != null && !existing.editableReport()) {
      throw new ConflictException("The trainee already has an active employment record of this type.", "ACTIVE_SPELL_ALREADY_EXISTS");
    }
    if (existing != null && !existing.matchesJoining()) {
      throw new ConflictException("The trainee has an active self-reported job that differs from this joining.", "RECRUITMENT_ACTIVE_SELF_REPORT");
    }
    Long effectiveEnrollment = enrollment == null && existing != null ? existing.enrollment() : enrollment;
    if (effectiveEnrollment != null && enrollment == null) validateCompletedTraining(trainee, effectiveEnrollment, joined);
    long verified = lookup("SELECT record_verification_status_id FROM ref_record_verification_status WHERE status_code='VERIFIED'");
    Long placement = effectiveEnrollment == null ? null :
        createRecruitmentPlacement(posting, application, effectiveEnrollment, offer, joined, verified, owner.userId());
    if (effectiveEnrollment != null && enrollment == null) {
      jdbc.update("UPDATE job_applications SET enrollment_id=? WHERE job_application_id=?", effectiveEnrollment, application);
    }

    long source = lookup("SELECT employment_info_source_id FROM ref_employment_info_source WHERE source_code='EMPLOYER_CONFIRMATION'");
    var now = LocalDateTime.now();
    long id;
    if (existing == null) {
      long active = lookup("SELECT employment_spell_status_id FROM ref_employment_spell_status WHERE status_code='ACTIVE'");
      var spell = new CreateEmploymentRecordRequest(number("EMP"), trainee, posting.engagementTypeId(), active, joined, source, verified);
      spell.setEmployerId(owner.id());
      spell.setPlacementId(placement);
      spell.setEnrollmentId(effectiveEnrollment);
      spell.setJobRoleId(posting.jobRoleId());
      spell.setWorkStateId(posting.stateId());
      spell.setWorkDistrictId(posting.districtId());
      spell.setIsCurrent(true);
      spell.setStartingSalary(offer.pay());
      spell.setSalaryFrequencyId(offer.frequency());
      spell.setCurrencyCode(posting.currencyCode());
      spell.setVerifiedAt(now);
      spell.setVerifiedByUserId(owner.userId());
      id = employment.createEmploymentRecord(spell).id();
    } else {
      id = existing.id();
      jdbc.update("""
          UPDATE employment_records SET employer_id=?,placement_id=?,enrollment_id=?,job_role_id=?,
            work_state_id=?,work_district_id=?,starting_salary=?,salary_frequency_id=?,currency_code=?,
            employment_info_source_id=?,record_verification_status_id=?,verified_at=?,verified_by_user_id=?
          WHERE employment_id=?
          """, owner.id(), placement, effectiveEnrollment, posting.jobRoleId(), posting.stateId(), posting.districtId(),
          offer.pay(), offer.frequency(), posting.currencyCode(), source, verified, now, owner.userId(), id);
      if (effectiveEnrollment != null) {
        jdbc.update("DELETE FROM employment_training_links WHERE employment_id=? AND enrollment_id=?", id, effectiveEnrollment);
      }
      int baseline = jdbc.update("""
          UPDATE salary_history SET salary_amount=?,salary_frequency_id=?,currency_code=?,observation_month_offset=0,
            employment_info_source_id=?,record_verification_status_id=?,verified_at=?,verified_by_user_id=?
          WHERE employment_id=? AND effective_from=?
          """, offer.pay(), offer.frequency(), posting.currencyCode(), source, verified, now, owner.userId(), id, joined);
      if (baseline > 0) {
        closeUnemployment(trainee, id, joined);
        analytics.evictOnPlacementTransition(this);
        return id;
      }
    }
    var pay = new CreateSalaryHistoryRequest();
    pay.setEmploymentId(id);
    pay.setTraineeId(trainee);
    pay.setEffectiveFrom(joined);
    pay.setSalaryAmount(offer.pay());
    pay.setSalaryFrequencyId(offer.frequency());
    pay.setCurrencyCode(posting.currencyCode());
    pay.setObservationMonthOffset(0);
    pay.setEmploymentInfoSourceId(source);
    pay.setRecordVerificationStatusId(verified);
    pay.setVerifiedAt(now);
    pay.setVerifiedByUserId(owner.userId());
    wages.createSalaryHistory(pay);
    closeUnemployment(trainee, id, joined);
    analytics.evictOnPlacementTransition(this);
    return id;
  }

  void linkRecruitmentTraining(long application, Long employmentId, long trainee, long enrollment) {
    if (employmentId == null) throw new ResourceNotFoundException("Employment record not found.");
    var record = employment.getEmploymentRecordById(employmentId);
    if (!record.traineeId().equals(trainee) || record.placementId() != null || record.enrollmentId() != null
        || !"EMPLOYER_CONFIRMATION".equals(record.employmentInfoSourceCode())
        || "REJECTED".equals(record.recordVerificationStatusCode())) {
      throw new ConflictException("This employment cannot be linked to training.", "EMPLOYMENT_TRAINING_NOT_LINKABLE");
    }
    validateCompletedTraining(trainee, enrollment, record.startDate());
    long postingId = jdbc.queryForObject("SELECT job_posting_id FROM job_applications WHERE job_application_id=?", Long.class, application);
    var posting = jobs.getJobPostingById(postingId);
    var offer = acceptedOffer(application, record.startDate());
    long verified = lookup("SELECT record_verification_status_id FROM ref_record_verification_status WHERE status_code='VERIFIED'");
    long placement = createRecruitmentPlacement(posting, application, enrollment, offer, record.startDate(), verified, record.verifiedByUserId());
    jdbc.update("UPDATE employment_records SET enrollment_id=?,placement_id=? WHERE employment_id=?", enrollment, placement, employmentId);
    analytics.evictOnPlacementTransition(this);
  }

  private RecruitmentPay acceptedOffer(long application, LocalDate joined) {
    return jdbc.query("""
        SELECT pay,salary_frequency_id,expected_joining_date,DATE(accepted_at_utc + INTERVAL 330 MINUTE)
        FROM job_recruitment_offers WHERE job_application_id=? AND accepted_at_utc IS NOT NULL
        """, (rs, row) -> new RecruitmentPay(rs.getBigDecimal(1), rs.getLong(2),
        rs.getObject(3, LocalDate.class), rs.getObject(4, LocalDate.class)), application)
        .stream().filter(offer -> !joined.isBefore(offer.accepted()))
        .findFirst().orElseThrow(() -> new BadRequestException("Joining cannot be before offer acceptance.", "JOIN_BEFORE_ACCEPTANCE"));
  }

  private long createRecruitmentPlacement(JobPostingResponse posting, long application, long enrollment,
      RecruitmentPay offer, LocalDate joined, long verified, Long actor) {
    var request = new CreatePlacementRecordRequest(number("PLC"), enrollment, posting.engagementTypeId(),
        lookup("SELECT placement_source_id FROM ref_placement_source WHERE source_code='JOB_PORTAL'"),
        lookup("SELECT placement_status_id FROM ref_placement_status WHERE status_code='JOINED'"),
        lookup("SELECT joining_status_id FROM ref_joining_status WHERE status_code='JOINED'"), verified);
    request.setEmployerId(posting.employerId());
    request.setJobPostingId(posting.id());
    request.setJobApplicationId(application);
    request.setJobRoleId(posting.jobRoleId());
    request.setWorkStateId(posting.stateId());
    request.setWorkDistrictId(posting.districtId());
    request.setCurrencyCode(posting.currencyCode());
    request.setExpectedJoiningDate(offer.expected());
    request.setActualJoiningDate(joined);
    request.setOfferedSalary(offer.pay());
    request.setJoiningSalary(offer.pay());
    request.setSalaryFrequencyId(offer.frequency());
    request.setVerifiedAt(LocalDateTime.now());
    request.setVerifiedByUserId(actor);
    return placements.createPlacementRecord(request).id();
  }

  private void validateCompletedTraining(long trainee, long enrollment, LocalDate joined) {
    if (!Boolean.TRUE.equals(jdbc.queryForObject("""
        SELECT EXISTS(SELECT 1 FROM training_enrollments e JOIN ref_enrollment_status s USING(enrollment_status_id)
          LEFT JOIN training_batches b USING(batch_id) WHERE e.enrollment_id=? AND e.trainee_id=?
          AND e.deleted_at IS NULL AND s.is_completed_flag=1 AND COALESCE(e.actual_completion_date,b.end_date)<=?)
        """, Boolean.class, enrollment, trainee, joined))) {
      throw new BadRequestException("Choose your own training completed by the joining date.", "INVALID_EMPLOYMENT_ENROLLMENT");
    }
  }

  private record ActiveJob(long id, Long enrollment, boolean editableReport, boolean matchesJoining) {}
  private record RecruitmentPay(java.math.BigDecimal pay, long frequency, LocalDate expected, LocalDate accepted) {}

  private void closeUnemployment(long trainee, long employmentId, LocalDate joined) {
    jdbc.update("""
        UPDATE trainee_unemployment_events SET is_current=0,end_date=?,succeeding_employment_id=?
        WHERE trainee_id=? AND is_current=1 AND start_date<=?
        """, joined, employmentId, trainee, joined);
  }

  public PagedResponse<EmployerPortal.Employment> employments(int page, int size) {
    return paged("""
        SELECT e.employment_id,CONCAT_WS(' ',t.first_name,t.last_name),
          COALESCE(NULLIF(TRIM(e.reported_job_title),''),j.job_role_name),e.start_date,e.end_date,
          CASE WHEN v.status_code='REJECTED' THEN 'DISPUTED' ELSE s.status_code END,
          COALESCE(pay.salary_amount,e.starting_salary),f.frequency_name,COALESCE(pay.currency_code,e.currency_code),
          e.is_current AND v.status_code<>'REJECTED',e.work_state_id,e.work_district_id,
          NULLIF(CONCAT_WS(', ',d.district_name,ws.state_name),'')
        FROM employment_records e JOIN trainees t USING(trainee_id)
        JOIN ref_employment_spell_status s USING(employment_spell_status_id)
        JOIN ref_record_verification_status v ON v.record_verification_status_id=e.record_verification_status_id
        LEFT JOIN job_roles j ON j.job_role_id=e.job_role_id
        LEFT JOIN states ws ON ws.state_id=e.work_state_id
        LEFT JOIN districts d ON d.district_id=e.work_district_id
        LEFT JOIN salary_history pay ON pay.salary_history_id=(
          SELECT x.salary_history_id FROM salary_history x JOIN ref_record_verification_status xv USING(record_verification_status_id)
          WHERE x.employment_id=e.employment_id AND xv.status_code<>'REJECTED' AND x.effective_from<=CURRENT_DATE
          ORDER BY x.effective_from DESC,x.salary_history_id DESC LIMIT 1)
        LEFT JOIN ref_salary_frequency f ON f.salary_frequency_id=COALESCE(pay.salary_frequency_id,e.salary_frequency_id)
        WHERE e.employer_id=? AND e.deleted_at IS NULL AND t.deleted_at IS NULL
        """, """
        SELECT COUNT(*) FROM employment_records e JOIN trainees t USING(trainee_id)
        WHERE e.employer_id=? AND e.deleted_at IS NULL AND t.deleted_at IS NULL
        """, "e.is_current DESC,e.start_date DESC,e.employment_id DESC", page, size, (rs, row) ->
        new EmployerPortal.Employment(rs.getLong(1), rs.getString(2), rs.getString(3), rs.getObject(4, LocalDate.class),
            rs.getObject(5, LocalDate.class), rs.getString(6), rs.getBigDecimal(7), rs.getString(8), rs.getString(9),
            rs.getBoolean(10), rs.getObject(11, Long.class), rs.getObject(12, Long.class), rs.getString(13)), employer().id());
  }

  public EmployerPortal.EmploymentTrainee employmentTrainee(long id) {
    long employerId = employer().id();
    return jdbc.query("""
        SELECT t.trainee_id,CONCAT_WS(' ',t.first_name,t.middle_name,t.last_name),t.registration_number,
          ed.education_name,COALESCE(NULLIF(t.email,''),u.email),t.phone
        FROM employment_records e JOIN trainees t USING(trainee_id)
        LEFT JOIN users u ON u.user_id=t.user_id AND u.deleted_at IS NULL
        LEFT JOIN ref_education_level ed ON ed.education_level_id=t.education_level_id
        WHERE e.employment_id=? AND e.employer_id=? AND e.deleted_at IS NULL AND t.deleted_at IS NULL
        """, (rs, row) -> {
      long traineeId = rs.getLong(1);
      String name = rs.getString(2);
      if (!consent.hasActiveConsent(traineeId, "EMPLOYER_SHARING") || !consent.hasActiveConsent(traineeId, "DATA_PROCESSING")) {
        return new EmployerPortal.EmploymentTrainee(name, false, null, null, null, null);
      }
      return new EmployerPortal.EmploymentTrainee(name, true, rs.getString(3), rs.getString(4), rs.getString(5), rs.getString(6));
    }, id, employerId).stream().findFirst()
        .orElseThrow(() -> new ResourceNotFoundException("Employment record for this employer was not found."));
  }

  @Transactional(isolation = Isolation.READ_COMMITTED)
  public void recordEmploymentChange(long id, EmployerPortal.EmploymentChange input) {
    var owner = employer();
    var job = lockEmployment(id, owner.id());
    employmentUpdates.record(job, owner.userId(), input);
    analytics.evictOnPlacementTransition(this);
  }

  @Transactional(isolation = Isolation.READ_COMMITTED)
  public void recordEmploymentPay(long id, EmployerPortal.EmploymentPay input) {
    var owner = employer();
    var job = lockEmployment(id, owner.id());
    if (!input.effectiveFrom().isAfter(job.startDate())) {
      throw new BadRequestException("A pay change must take effect after the joining date.", "INVALID_PAY_CHANGE_DATE");
    }
    var pay = new CreateSalaryHistoryRequest();
    pay.setEmploymentId(id);
    pay.setTraineeId(job.traineeId());
    pay.setEffectiveFrom(input.effectiveFrom());
    pay.setSalaryAmount(input.pay());
    pay.setSalaryFrequencyId(input.payFrequencyId());
    pay.setCurrencyCode(job.currencyCode());
    pay.setEmploymentInfoSourceId(lookup("SELECT employment_info_source_id FROM ref_employment_info_source WHERE source_code='EMPLOYER_CONFIRMATION'"));
    pay.setRecordVerificationStatusId(lookup("SELECT record_verification_status_id FROM ref_record_verification_status WHERE status_code='VERIFIED'"));
    pay.setVerifiedAt(LocalDateTime.now());
    pay.setVerifiedByUserId(owner.userId());
    var sameDate = wages.getSalaryHistoryByEmploymentRecord(id).stream()
        .filter(row -> input.effectiveFrom().equals(row.effectiveFrom())).findFirst().orElse(null);
    if (sameDate != null && !"TRAINEE_DECLARATION".equals(sameDate.employmentInfoSourceCode())) {
      throw new ConflictException("A pay change is already recorded for this date.", "PAY_CHANGE_ALREADY_EXISTS");
    }
    if (sameDate == null) {
      wages.createSalaryHistory(pay);
    } else {
      var update = new in.gov.sih.sih26135.dto.request.UpdateSalaryHistoryRequest();
      update.setSalaryAmount(input.pay());
      update.setSalaryFrequencyId(input.payFrequencyId());
      update.setEmploymentInfoSourceId(pay.getEmploymentInfoSourceId());
      update.setRecordVerificationStatusId(pay.getRecordVerificationStatusId());
      update.setVerifiedAt(pay.getVerifiedAt());
      update.setVerifiedByUserId(owner.userId());
      wages.updateSalaryHistory(sameDate.id(), update);
    }
    analytics.evictOnWageObservation(this);
  }

  @Transactional(isolation = Isolation.READ_COMMITTED)
  public void recordEmploymentExit(long id, EmployerPortal.EmploymentExit input) {
    var owner = employer();
    var job = lockEmployment(id, owner.id());
    if (input.date().isBefore(job.startDate())) {
      throw new BadRequestException("The exit cannot be before the joining date.", "INVALID_EMPLOYMENT_EXIT");
    }
    long source = lookup("SELECT employment_info_source_id FROM ref_employment_info_source WHERE source_code='EMPLOYER_CONFIRMATION'");
    long verified = lookup("SELECT record_verification_status_id FROM ref_record_verification_status WHERE status_code='VERIFIED'");
    recordExit(id, new EmployerPortal.VerdictRequest(EmployerPortal.Decision.REPORT_EXIT, input.notes(), null,
        input.date(), input.reasonId(), input.separationNatureId()), owner.userId(), source, verified);
  }

  private in.gov.sih.sih26135.dto.response.EmploymentRecordResponse lockEmployment(long id, long employerId) {
    var trainee = jdbc.query("""
        SELECT trainee_id FROM employment_records WHERE employment_id=? AND employer_id=? AND deleted_at IS NULL
        """, (rs, row) -> rs.getLong(1), id, employerId).stream().findFirst()
        .orElseThrow(() -> new ResourceNotFoundException("Employment record for this employer was not found."));
    jdbc.queryForObject("SELECT trainee_id FROM trainees WHERE trainee_id=? FOR UPDATE", Long.class, trainee);
    jdbc.queryForObject("SELECT employment_id FROM employment_records WHERE employment_id=? FOR UPDATE", Long.class, id);
    var job = employment.getEmploymentRecordById(id);
    if (!Boolean.TRUE.equals(job.isCurrent()) || job.deletedAt() != null || !java.util.Objects.equals(job.employerId(), employerId)
        || "REJECTED".equals(job.recordVerificationStatusCode())) {
      throw new ConflictException("Choose a current employment record.", "EMPLOYMENT_NOT_CURRENT");
    }
    return job;
  }

  @Transactional(isolation = Isolation.READ_COMMITTED)
  public PlacementToEmploymentTransitionResponse confirm(long placementId, EmployerPortal.ConfirmPlacementRequest input) {
    Employer employer = employer();
    if (jdbc.queryForList("""
        SELECT placement_id FROM placement_records
        WHERE placement_id = ? AND employer_id = ? AND deleted_at IS NULL FOR UPDATE
        """, Long.class, placementId, employer.id()).isEmpty()) {
      throw new ResourceNotFoundException("Placement for this employer was not found");
    }
    var placement = placements.getPlacementRecordById(placementId);
    if (!confirmable(placement.placementStatusCode(), placement.joiningStatusCode())) {
      throw new ConflictException("This placement is not eligible for joining confirmation.", "PLACEMENT_NOT_CONFIRMABLE");
    }
    activeJobRole(input.jobRoleId());
    var update = new UpdatePlacementRecordRequest();
    update.setJobRoleId(input.jobRoleId());
    update.setActualJoiningDate(input.joiningDate());
    update.setOfferedSalary(input.offeredPay());
    update.setJoiningSalary(input.offeredPay());
    update.setSalaryFrequencyId(input.payFrequencyId());
    long confirmed = lookup("SELECT record_verification_status_id FROM ref_record_verification_status WHERE status_code='VERIFIED'");
    var confirmedAt = LocalDateTime.now();
    update.setRecordVerificationStatusId(confirmed);
    update.setVerifiedAt(confirmedAt);
    update.setVerifiedByUserId(employer.userId());
    placements.updatePlacementRecord(placementId, update);

    long source = lookup("SELECT employment_info_source_id FROM ref_employment_info_source WHERE source_code = 'EMPLOYER_CONFIRMATION'");
    long active = lookup("SELECT employment_spell_status_id FROM ref_employment_spell_status WHERE status_code = 'ACTIVE'");
    var spell = new CreateEmploymentRecordRequest(number("EMP"), placement.traineeId(), placement.engagementTypeId(),
        active, input.joiningDate(), source, confirmed);
    spell.setIsCurrent(true);
    spell.setVerifiedAt(confirmedAt);
    spell.setVerifiedByUserId(employer.userId());
    var baseline = new CreateSalaryHistoryRequest();
    baseline.setEmploymentInfoSourceId(source);
    baseline.setRecordVerificationStatusId(confirmed);
    baseline.setVerifiedAt(confirmedAt);
    baseline.setVerifiedByUserId(employer.userId());
    baseline.setObservationMonthOffset(0);
    return lifecycle.orchestratePlacementToEmployment(new PlacementToEmploymentTransitionRequest(
        placementId, spell, baseline,
        lookup("SELECT joining_status_id FROM ref_joining_status WHERE status_code = 'JOINED'"),
        lookup("SELECT placement_status_id FROM ref_placement_status WHERE status_code = 'JOINED'")));
  }

  public PagedResponse<EmployerPortal.Verification> verifications(boolean pending, int page, int size) {
    long employerId = employer().id();
    String filter = pending ? " AND rs.is_open_flag = 1" : "";
    return paged(CASE_SELECT + filter, "SELECT COUNT(*) " + CASE_SCOPE + filter,
        pending ? "r.due_at IS NULL, r.due_at, r.employment_verification_request_id" : "r.employment_verification_request_id DESC",
        page, size, EmployerPortalService::verification, employerId);
  }

  @Transactional(isolation = Isolation.READ_COMMITTED)
  public EmployerPortal.Verification submitVerdict(long requestId, EmployerPortal.VerdictRequest input, MultipartFile evidence) {
    Employer employer = employer();
    var target = jdbc.query("""
        SELECT e.employment_id, rs.is_open_flag, e.start_date, e.is_current
        """ + CASE_SCOPE + " AND r.employment_verification_request_id = ? FOR UPDATE OF r, e",
        (rs, row) -> new VerificationTarget(rs.getLong(1), rs.getBoolean(2), rs.getObject(3, LocalDate.class), rs.getBoolean(4)),
        employer.id(), requestId).stream().findFirst()
        .orElseThrow(() -> new ResourceNotFoundException("Verification request for this employer was not found"));
    if (!target.open()) {
      throw new ConflictException("This verification request has already been closed.", "VERIFICATION_REQUEST_CLOSED");
    }
    validateDecision(input, target);
    boolean dispute = input.decision() == EmployerPortal.Decision.DISPUTE;
    long resultStatus = requiredReference("SELECT record_verification_status_id FROM ref_record_verification_status WHERE status_code = ?",
        dispute ? "REJECTED" : "VERIFIED", "Verification result");
    long source = lookup("SELECT employment_info_source_id FROM ref_employment_info_source WHERE source_code = 'EMPLOYER_CONFIRMATION'");
    var verdict = new CreateEmploymentVerificationRequest(number("VER"), target.employmentId(), resultStatus,
        lookup("SELECT employment_verification_method_id FROM ref_employment_verification_method WHERE method_code = 'EMPLOYER_PORTAL'"), null);
    verdict.setEmploymentVerificationRequestId(requestId);
    verdict.setEmploymentInfoSourceId(source);
    verdict.setEmployerRespondentUserId(employer.userId());
    verdict.setEmployerConfirmedFlag(!dispute);
    verdict.setVerifiedAt(LocalDateTime.now());
    if (dispute) {
      verdict.setEmploymentVerificationRejectionReasonId(input.rejectionReasonId());
      verdict.setRejectionNotes(input.notes());
    } else {
      verdict.setNotes(input.notes());
    }

    var proof = evidence == null ? List.<CreateEmploymentVerificationEvidenceRequest>of()
        : List.of(evidenceRequest(evidence, employer.userId()));
    lifecycle.orchestrateEmploymentVerificationVerdict(new RecordVerificationVerdictRequest(verdict, proof,
        lookup("SELECT employment_verification_request_status_id FROM ref_employment_verification_request_status WHERE status_code = 'COMPLETED'"),
        resultStatus));
    if (input.decision() == EmployerPortal.Decision.REPORT_EXIT) {
      recordExit(target.employmentId(), input, employer.userId(), source, resultStatus);
    }
    entityManager.flush();
    return jdbc.queryForObject(CASE_SELECT + " AND r.employment_verification_request_id = ?",
        EmployerPortalService::verification, employer.id(), requestId);
  }

  public String evidenceReference(long requestId, long evidenceId) {
    long employerId = employer().id();
    return jdbc.query("""
        SELECT x.document_reference_code
        FROM employment_verification_evidence x
        JOIN employment_verifications v ON v.employment_verification_id = x.employment_verification_id
        JOIN employment_verification_requests r ON r.employment_verification_request_id = v.employment_verification_request_id
        JOIN employment_records e ON e.employment_id = r.employment_id AND e.employer_id = r.employer_id AND e.deleted_at IS NULL
        WHERE r.employer_id = ? AND r.employment_verification_request_id = ?
          AND x.employment_verification_evidence_id = ?
        """, (rs, row) -> rs.getString(1), employerId, requestId, evidenceId).stream().findFirst()
        .orElseThrow(() -> new ResourceNotFoundException("Verification evidence was not found"));
  }

  private void validateDecision(EmployerPortal.VerdictRequest input, VerificationTarget target) {
    if (input.decision() == EmployerPortal.Decision.DISPUTE && input.rejectionReasonId() == null) {
      throw new BadRequestException("Select a reason for disputing this employment claim.", "REJECTION_REASON_REQUIRED");
    }
    if (input.decision() == EmployerPortal.Decision.REPORT_EXIT
        && (!target.current() || input.exitDate() == null || input.exitDate().isBefore(target.startDate())
            || input.exitReasonId() == null || input.separationNatureId() == null)) {
      throw new BadRequestException("An active employment and a valid separation date, reason and type are required.", "INVALID_EMPLOYMENT_EXIT");
    }
  }

  private void recordExit(long employmentId, EmployerPortal.VerdictRequest input, long actor, long source, long verified) {
    var exit = new CreateEmploymentExitEventRequest(employmentId, input.exitDate(), input.exitReasonId(), input.separationNatureId(), source, verified);
    exit.setRemarks(input.notes());
    exit.setVerifiedAt(LocalDateTime.now());
    exit.setVerifiedByUserId(actor);
    var job = employment.getEmploymentRecordById(employmentId);
    boolean hasWorkOrPeriod = Boolean.TRUE.equals(jdbc.queryForObject("""
        SELECT EXISTS(SELECT 1 FROM employment_records e
          JOIN ref_record_verification_status v USING(record_verification_status_id)
          WHERE e.trainee_id=? AND e.employment_id<>? AND e.deleted_at IS NULL AND v.status_code<>'REJECTED'
            AND (e.is_current=1 OR e.end_date>?) )
          OR EXISTS(SELECT 1 FROM trainee_unemployment_events u WHERE u.trainee_id=?
            AND (u.is_current=1 OR u.start_date>=?))
        """, Boolean.class, job.traineeId(), employmentId, input.exitDate(), job.traineeId(), input.exitDate()));
    CreateTraineeUnemploymentEventRequest unemployment = null;
    if (!hasWorkOrPeriod) {
      unemployment = new CreateTraineeUnemploymentEventRequest(job.traineeId(), input.exitDate(),
          lookup("SELECT employment_status_id FROM ref_employment_status WHERE status_code='UNEMPLOYED'"),
          lookup("SELECT unemployment_reason_id FROM ref_unemployment_reason WHERE reason_code='OTHER'"), source, verified);
      unemployment.setVerifiedAt(LocalDateTime.now());
      unemployment.setVerifiedByUserId(actor);
    }
    var result = lifecycle.orchestrateEmploymentExitAndUnemployment(new EmploymentExitAndUnemploymentRequest(exit, unemployment));
    String status = switch (result.exitEvent().separationNatureCode()) {
      case "CONTRACT_END" -> "COMPLETED";
      case "INVOLUNTARY" -> "TERMINATED";
      default -> "ENDED";
    };
    var update = new UpdateEmploymentRecordRequest();
    update.setEmploymentSpellStatusId(requiredReference(
        "SELECT employment_spell_status_id FROM ref_employment_spell_status WHERE status_code = ?", status, "Employment status"));
    employment.updateEmploymentRecord(employmentId, update);
  }

  private CreateEmploymentVerificationEvidenceRequest evidenceRequest(MultipartFile evidence, long userId) {
    var stored = files.save(evidence);
    var request = new CreateEmploymentVerificationEvidenceRequest(null,
        lookup("SELECT employment_verification_evidence_type_id FROM ref_employment_verification_evidence_type WHERE type_code = 'PAYSLIP'"),
        stored.reference(), LocalDateTime.now());
    request.setContentSha256(stored.sha256());
    request.setOriginalFilename(stored.filename());
    request.setUploadedByUserId(userId);
    return request;
  }

  private Employer employer() {
    var user = scope.resolveAuthenticatedUser().orElseThrow(() -> new AccessDeniedException("Employer account is unavailable"));
    if (user.getEmployerId() == null || user.getDeletedAt() != null) {
      throw new AccessDeniedException("Your account needs an approved employer profile.");
    }
    scope.validateEmployerScope(user.getEmployerId());
    return jdbc.query("""
        SELECT e.employer_name FROM employers e
        JOIN ref_lifecycle_status s ON s.lifecycle_status_id = e.lifecycle_status_id
        WHERE e.employer_id = ? AND e.deleted_at IS NULL AND s.status_code = 'ACTIVE'
        """, (rs, row) -> new Employer(user.getEmployerId(), user.getId(), rs.getString(1)), user.getEmployerId())
        .stream().findFirst().orElseThrow(() -> new AccessDeniedException("Your employer profile is inactive."));
  }

  private EmployerPortal.Vacancy vacancy(ResultSet rs, int row) throws SQLException {
    long id = rs.getLong(1);
    var skills = jdbc.query("""
        SELECT sk.skill_id, sk.skill_name, l.level_name FROM job_posting_skills x
        JOIN skills sk ON sk.skill_id = x.skill_id JOIN skill_levels l ON l.skill_level_id = x.required_skill_level_id
        WHERE x.job_posting_id = ? ORDER BY sk.skill_name
        """, (result, index) -> new EmployerPortal.VacancySkill(result.getLong(1), result.getString(2), result.getString(3)), id);
    String stage = rs.getString(15);
    String degree = rs.getString(14);
    return new EmployerPortal.Vacancy(id, rs.getString(2), rs.getString(3), rs.getString(4), degree == null ? rs.getString(5) : degree,
        rs.getString(6), rs.getInt(7), rs.getBigDecimal(8), rs.getBigDecimal(9), rs.getString(10),
        rs.getString(11), stage == null ? rs.getString(12) : stage, rs.getObject(13, LocalDate.class), skills, stage != null);
  }

  private static EmployerPortal.Verification verification(ResultSet rs, int row) throws SQLException {
    return new EmployerPortal.Verification(rs.getLong(1), rs.getString(2), rs.getString(3), rs.getString(4), rs.getString(5),
        rs.getObject(6, LocalDate.class), rs.getObject(7, LocalDate.class), rs.getBigDecimal(8), rs.getString(9), rs.getString(10),
        rs.getObject(11, LocalDateTime.class), rs.getObject(12, LocalDateTime.class), rs.getString(13), rs.getString(14),
        rs.getString(15), rs.getBoolean(16), rs.getBoolean(17), rs.getObject(18, Long.class), rs.getString(19));
  }

  private void activeJobRole(long id) {
    requiredReference("""
        SELECT j.job_role_id FROM job_roles j JOIN ref_lifecycle_status s ON s.lifecycle_status_id = j.lifecycle_status_id
        WHERE j.job_role_id = ? AND j.deleted_at IS NULL AND s.status_code = 'ACTIVE'
        """, id, "Job role");
  }

  private <T> PagedResponse<T> paged(String select, String count, String order, int page, int size, RowMapper<T> mapper, long employerId) {
    var pageable = PageRequest.of(page, size);
    var rows = jdbc.query(select + " ORDER BY " + order + " LIMIT ? OFFSET ?", mapper, employerId, size, pageable.getOffset());
    return PagedResponse.of(new PageImpl<>(rows, pageable, jdbc.queryForObject(count, Long.class, employerId)));
  }

  private List<EmployerPortal.Reference> references(String sql, Object... args) {
    return jdbc.query(sql, (rs, row) -> new EmployerPortal.Reference(rs.getLong(1), rs.getString(2)), args);
  }

  private long lookup(String sql) {
    return jdbc.queryForObject(sql, Long.class);
  }

  private long requiredReference(String sql, Object value, String label) {
    return jdbc.queryForList(sql, Long.class, value).stream().findFirst()
        .orElseThrow(() -> new BadRequestException(label + " is unavailable.", "INVALID_REFERENCE"));
  }

  private static boolean confirmable(String status, String joining) {
    return CONFIRMABLE_PLACEMENTS.contains(status) && !"NO_SHOW".equals(joining);
  }

  private static String number(String prefix) {
    return prefix + "-" + UUID.randomUUID().toString().replace("-", "").substring(0, 26).toUpperCase(java.util.Locale.ROOT);
  }

  private record Employer(long id, long userId, String name) {}
  private record VerificationTarget(long employmentId, boolean open, LocalDate startDate, boolean current) {}
}
