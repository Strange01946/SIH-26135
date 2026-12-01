package in.gov.sih.sih26135.service;

import in.gov.sih.sih26135.dto.request.AnalyticsFilterCriteria;
import in.gov.sih.sih26135.dto.trainee.TraineeDocuments;
import in.gov.sih.sih26135.dto.trainee.TraineeDocuments.Applicability;
import in.gov.sih.sih26135.dto.trainee.TraineeDocuments.IdentityProof;
import in.gov.sih.sih26135.dto.trainee.TraineeDocuments.Slot;
import in.gov.sih.sih26135.dto.trainee.TraineeDocuments.Status;
import in.gov.sih.sih26135.dto.trainee.TraineeDocuments.Type;
import in.gov.sih.sih26135.exception.BadRequestException;
import in.gov.sih.sih26135.exception.ConflictException;
import in.gov.sih.sih26135.exception.ResourceNotFoundException;
import in.gov.sih.sih26135.response.PagedResponse;
import in.gov.sih.sih26135.security.WorkflowSecurityScopeValidator;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.LocalDateTime;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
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
public class TraineeDocumentService {
  private static final String DOCUMENT_COLUMNS = """
      d.document_id,d.checklist_slot,d.document_type,d.media_type,d.version,d.review_status,
      d.submitted_at,d.reviewed_at,d.rejection_reason
      """;
  private static final String ACTIVE_REQUIREMENT = """
      EXISTS (SELECT 1 FROM vw_trainee_document_requirements r
        WHERE r.trainee_id=d.trainee_id AND r.checklist_slot=d.checklist_slot AND r.applicability='REQUIRED'
          AND r.proof_context=d.proof_context)
      """;
  private static final String REQUIRED_SUBMISSIONS = " AND " + ACTIVE_REQUIREMENT;
  private static final String REVIEW_SCOPE = """
      FROM trainee_documents d JOIN trainees t USING(trainee_id)
      JOIN states s ON s.state_id=t.state_id JOIN districts g ON g.district_id=t.district_id
      WHERE t.deleted_at IS NULL AND (? IS NULL OR t.state_id=?) AND (? IS NULL OR t.district_id=?)
      """;
  private final JdbcTemplate jdbc;
  private final WorkflowSecurityScopeValidator scope;
  private final TraineeConsentService consent;
  private final TraineeDocumentFiles files;
  private final AuditLogService audit;

  public TraineeDocumentService(JdbcTemplate jdbc, WorkflowSecurityScopeValidator scope, TraineeConsentService consent,
      TraineeDocumentFiles files, AuditLogService audit) {
    this.jdbc = jdbc;
    this.scope = scope;
    this.consent = consent;
    this.files = files;
    this.audit = audit;
  }

  public static String badgeSql(String trainee) {
    return "COALESCE((SELECT ds.documents_verified FROM vw_trainee_document_status ds WHERE ds.trainee_id=" + trainee + "),0)";
  }

  @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
  public TraineeDocuments.OwnDocuments own() {
    long traineeId = trainee();
    var checklist = jdbc.query("SELECT " + DOCUMENT_COLUMNS + """
        ,r.checklist_slot AS required_slot,r.applicability,r.proof_context
        FROM vw_trainee_document_requirements r LEFT JOIN trainee_documents d
          ON d.trainee_id=r.trainee_id AND d.checklist_slot=r.checklist_slot AND r.applicability='REQUIRED'
            AND d.proof_context=r.proof_context
        WHERE r.trainee_id=?
        """, (rs, row) -> {
      var slot = Slot.valueOf(rs.getString("required_slot"));
      var applicability = Applicability.valueOf(rs.getString("applicability"));
      var document = rs.getObject(1) != null ? document(rs) : null;
      var options = slot.proofTypes().size() == 1 ? List.<TraineeDocuments.ProofOption>of()
          : slot.proofTypes().stream().map(type -> new TraineeDocuments.ProofOption(type, type.label())).toList();
      return new TraineeDocuments.Requirement(slot, slot.label(), slot.proofTypes().contains(Type.MARKSHEET),
          applicability, options, document, rs.getString("proof_context"));
    }, traineeId).stream().sorted(Comparator.comparing(TraineeDocuments.Requirement::slot)).toList();
    var previous = jdbc.query("SELECT " + DOCUMENT_COLUMNS + """
        FROM trainee_documents d WHERE d.trainee_id=? AND d.checklist_slot IS NOT NULL AND d.proof_context<>'profile' AND NOT
        """ + ACTIVE_REQUIREMENT + " ORDER BY d.submitted_at DESC,d.document_id DESC",
        (rs, row) -> document(rs), traineeId);
    var options = Arrays.stream(IdentityProof.values())
        .map(proof -> new TraineeDocuments.IdentityOption(proof, proof.type().label())).toList();
    return jdbc.queryForObject("SELECT c.education_name,c.employment_code,c.employment_status," + badgeSql("c.trainee_id")
        + " FROM vw_trainee_document_context c WHERE c.trainee_id=?", (rs, row) ->
          new TraineeDocuments.OwnDocuments(options, checklist, rs.getString(1), rs.getString(2), rs.getString(3), rs.getBoolean(4), previous), traineeId);
  }

  @Transactional(isolation = Isolation.READ_COMMITTED)
  public long submit(TraineeDocuments.Upload input, MultipartFile file) {
    long trainee = trainee();
    lockTrainee(trainee);
    consent.validateConsent(trainee, "DATA_PROCESSING");
    Slot slot = input.slot();
    String context = requireSlot(trainee, slot);
    if (input.proofContext() != null) requireContext(input.proofContext(), context);
    if (Boolean.TRUE.equals(jdbc.queryForObject("""
        SELECT EXISTS(SELECT 1 FROM trainee_documents WHERE trainee_id=? AND checklist_slot=? AND proof_context=?)
        """, Boolean.class, trainee, slot.name(), context))) {
      throw new ConflictException("This checklist item already has a submission. Replace it if it was rejected.", "DOCUMENT_SLOT_OCCUPIED");
    }
    Type type = submissionType(slot, input.proofType(), input.identityProof());
    requireMasked(type, input.masked());
    var encrypted = files.encrypt(file, binding(trainee, type.name()));
    jdbc.update("""
        INSERT INTO trainee_documents(trainee_id,checklist_slot,proof_context,document_type,media_type,encrypted_file)
        VALUES (?,?,?,?,?,?)
        """, trainee, slot.name(), context, type.name(), encrypted.mediaType(), encrypted.bytes());
    long id = jdbc.queryForObject("SELECT LAST_INSERT_ID()", Long.class);
    audit("CREATE", id, 1, Status.PENDING);
    return id;
  }

  @Transactional(isolation = Isolation.READ_COMMITTED)
  public void replace(long id, TraineeDocuments.Replacement input, MultipartFile file) {
    long traineeId = trainee();
    lockTrainee(traineeId);
    consent.validateConsent(traineeId, "DATA_PROCESSING");
    var target = jdbc.query("SELECT " + DOCUMENT_COLUMNS + ",d.proof_context " + """
        FROM trainee_documents d WHERE d.document_id=? AND d.trainee_id=? AND d.checklist_slot IS NOT NULL FOR UPDATE
        """, (rs, row) -> new DocumentSubmission(document(rs), rs.getString("proof_context")), id, traineeId)
        .stream().findFirst().orElseThrow(TraineeDocumentService::missing);
    var current = target.document();
    if (current.status() != Status.REJECTED || input.version() != current.version()) {
      throw new ConflictException("Refresh the list and select the latest rejected document to replace.", "DOCUMENT_NOT_REPLACEABLE");
    }
    requireContext(target.context(), requireSlot(traineeId, current.slot()));
    Type type = submissionType(current.slot(), input.proofType(), input.identityProof());
    requireMasked(type, input.masked());
    var encrypted = files.encrypt(file, binding(traineeId, type.name()));
    jdbc.update("""
        UPDATE trainee_documents SET document_type=?,media_type=?,encrypted_file=?,version=version+1,review_status='PENDING',
          submitted_at=CURRENT_TIMESTAMP(6),reviewed_at=NULL,reviewed_by_user_id=NULL,rejection_reason=NULL
        WHERE document_id=?
        """, type.name(), encrypted.mediaType(), encrypted.bytes(), id);
    audit("UPDATE", id, current.version() + 1, Status.PENDING);
  }

  public TraineeDocuments.PrivateFile ownFile(long id) {
    return privateFile(id, trainee(), null);
  }

  public TraineeDocuments.PrivateFile reviewFile(long id) {
    return privateFile(id, null, reviewer());
  }

  private TraineeDocuments.PrivateFile privateFile(long id, Long traineeId, Reviewer reviewer) {
    String columns = "SELECT d.trainee_id,d.document_type,d.media_type,d.encrypted_file ";
    String query = traineeId != null ? columns + "FROM trainee_documents d WHERE d.document_id=? AND d.trainee_id=?"
        : columns + REVIEW_SCOPE + REQUIRED_SUBMISSIONS + " AND d.document_id=?";
    Object[] args = traineeId != null ? new Object[]{id, traineeId}
        : new Object[]{reviewer.state(), reviewer.state(), reviewer.district(), reviewer.district(), id};
    return jdbc.query(query, (rs, row) -> {
      long owner = rs.getLong(1);
      if (reviewer != null) consent.validateConsent(owner, "DATA_PROCESSING");
      return new TraineeDocuments.PrivateFile(rs.getString(3),
          files.decrypt(rs.getBytes(4), binding(owner, rs.getString(2))));
    }, args).stream().findFirst().orElseThrow(TraineeDocumentService::missing);
  }

  public PagedResponse<TraineeDocuments.ReviewItem> queue(Status status, String search, int page, int size) {
    var reviewer = reviewer();
    String filter = REVIEW_SCOPE + REQUIRED_SUBMISSIONS + """
        AND d.review_status=? AND (?='' OR t.registration_number LIKE CONCAT('%',?,'%')
          OR CONCAT_WS(' ',t.first_name,t.middle_name,t.last_name) LIKE CONCAT('%',?,'%'))
        """;
    var match = search.strip();
    var pageable = PageRequest.of(page, size);
    var items = jdbc.query("SELECT " + DOCUMENT_COLUMNS + """
        ,CONCAT_WS(' ',t.first_name,t.middle_name,t.last_name),t.registration_number,g.district_name,s.state_name,
        """ + badgeSql("t.trainee_id") + " " + filter + " ORDER BY d.submitted_at DESC,d.document_id DESC LIMIT ? OFFSET ?",
        (rs, row) -> new TraineeDocuments.ReviewItem(document(rs), rs.getString(10), rs.getString(11), rs.getString(12),
            rs.getString(13), rs.getBoolean(14)),
        reviewer.state(), reviewer.state(), reviewer.district(), reviewer.district(), status.name(), match, match, match, size,
        pageable.getOffset());
    long total = jdbc.queryForObject("SELECT COUNT(*) " + filter, Long.class, reviewer.state(), reviewer.state(),
        reviewer.district(), reviewer.district(), status.name(), match, match, match);
    return PagedResponse.of(new PageImpl<>(items, pageable, total));
  }

  @Transactional(isolation = Isolation.READ_COMMITTED)
  public void review(long id, TraineeDocuments.Verdict verdict) {
    var reviewer = reviewer();
    String reason = clean(verdict.reason());
    if (verdict.status() == Status.PENDING || (verdict.status() == Status.REJECTED && reason == null)) {
      throw new BadRequestException("Choose verified or rejected and provide a reason for rejection.", "INVALID_DOCUMENT_VERDICT");
    }
    var queued = jdbc.query("SELECT " + DOCUMENT_COLUMNS + ",d.trainee_id,d.proof_context " + REVIEW_SCOPE
        + " AND d.document_id=? AND d.checklist_slot IS NOT NULL FOR UPDATE OF t,d",
        (rs, row) -> new ReviewTarget(document(rs), rs.getLong("trainee_id"), rs.getString("proof_context")), reviewer.state(), reviewer.state(),
        reviewer.district(), reviewer.district(), id).stream().findFirst().orElseThrow(TraineeDocumentService::missing);
    var current = queued.document();
    if (current.version() != verdict.version() || current.status() != Status.PENDING) {
      throw new ConflictException("This submission has changed. Refresh the review queue.", "DOCUMENT_REVIEW_STALE");
    }
    requireContext(queued.context(), requireSlot(queued.traineeId(), current.slot()));
    consent.validateConsent(queued.traineeId(), "DATA_PROCESSING");
    if (verdict.status() == Status.VERIFIED) requireMasked(current.type(), verdict.masked());
    jdbc.update("""
        UPDATE trainee_documents SET review_status=?,reviewed_at=CURRENT_TIMESTAMP(6),reviewed_by_user_id=?,rejection_reason=?
        WHERE document_id=?
        """, verdict.status().name(), reviewer.userId(), verdict.status() == Status.REJECTED ? reason : null, id);
    audit("UPDATE", id, current.version(), verdict.status());
  }

  private long trainee() {
    return scope.resolveAuthenticatedTrainee().filter(row -> row.getDeletedAt() == null)
        .orElseThrow(() -> new ResourceNotFoundException("Trainee profile not found")).getId();
  }

  private Reviewer reviewer() {
    var criteria = new AnalyticsFilterCriteria();
    scope.applyGovernmentMisScope(criteria);
    var actor = scope.resolveAuthenticatedUser().filter(user -> user.getDeletedAt() == null && Long.valueOf(2).equals(user.getUserStatusId())
        && user.getEmployerId() == null && user.getTrainingProviderId() == null)
        .orElseThrow(() -> new AccessDeniedException("Access denied"));
    return new Reviewer(actor.getId(), criteria.getStateId(), criteria.getDistrictId());
  }

  private void lockTrainee(long trainee) {
    jdbc.queryForObject("SELECT trainee_id FROM trainees WHERE trainee_id=? FOR UPDATE", Long.class, trainee);
  }

  private void audit(String operation, long id, int version, Status status) {
    audit.recordStateChange(operation, "TraineeDocument", id, "Trainee document status recorded",
        null, Map.of("version", version, "status", status.name()), List.of());
  }

  private static TraineeDocuments.Document document(ResultSet rs) throws SQLException {
    var slot = Slot.valueOf(rs.getString(2));
    var type = Type.valueOf(rs.getString(3));
    return new TraineeDocuments.Document(rs.getLong(1), slot, slot.label(), type, type.label(), rs.getString(4), rs.getInt(5),
        Status.valueOf(rs.getString(6)), rs.getObject(7, LocalDateTime.class), rs.getObject(8, LocalDateTime.class), rs.getString(9));
  }

  private String requireSlot(long trainee, Slot slot) {
    return jdbc.queryForList("""
        SELECT proof_context FROM vw_trainee_document_requirements WHERE trainee_id=? AND checklist_slot=? AND applicability='REQUIRED'
        """, String.class, trainee, slot.name()).stream().findFirst().orElseThrow(() ->
        new BadRequestException("This document is not required by the current checklist.", "DOCUMENT_SLOT_NOT_REQUIRED"));
  }

  private static void requireContext(String submitted, String current) {
    if (!submitted.equals(current)) throw new ConflictException(
        "The details for this proof have changed. Refresh the checklist and upload or review the current proof.", "DOCUMENT_CONTEXT_CHANGED");
  }

  private static Type submissionType(Slot slot, Type type, IdentityProof identityProof) {
    if (identityProof != null) {
      if (slot != Slot.IDENTITY || type != null) {
        throw new BadRequestException("Choose one supported document for the identity proof item.", "INVALID_IDENTITY_PROOF_CHOICE");
      }
      type = identityProof.type();
    }
    var options = slot.proofTypes();
    if (type == null && options.size() == 1) return options.get(0);
    if (type == null || !options.contains(type)) {
      throw new BadRequestException("Choose a supported document for " + slot.label() + ".", "INVALID_DOCUMENT_PROOF_CHOICE");
    }
    return type;
  }

  private static String clean(String value) {
    return value == null || value.isBlank() ? null : value.strip();
  }

  private static void requireMasked(Type type, boolean masked) {
    if (type == Type.AADHAAR && !masked) {
      throw new BadRequestException("Confirm that the Aadhaar copy is masked.", "MASKED_AADHAAR_REQUIRED");
    }
    if (type == Type.BANK_CREDIT && !masked) {
      throw new BadRequestException("Confirm that the salary credit proof is masked.", "MASKED_SALARY_PROOF_REQUIRED");
    }
  }

  private static String binding(long trainee, String type) { return trainee + ":" + type; }
  private static ResourceNotFoundException missing() { return new ResourceNotFoundException("Trainee document not found"); }
  private record Reviewer(long userId, Long state, Long district) {}
  private record DocumentSubmission(TraineeDocuments.Document document, String context) {}
  private record ReviewTarget(TraineeDocuments.Document document, long traineeId, String context) {}
}
