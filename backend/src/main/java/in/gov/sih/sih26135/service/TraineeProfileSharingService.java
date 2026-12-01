package in.gov.sih.sih26135.service;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import in.gov.sih.sih26135.dto.career.CareerSkills;
import in.gov.sih.sih26135.entity.Trainee;
import in.gov.sih.sih26135.exception.BadRequestException;
import in.gov.sih.sih26135.exception.ResourceNotFoundException;
import in.gov.sih.sih26135.security.WorkflowSecurityScopeValidator;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.time.LocalDate;
import java.util.Comparator;
import java.util.HashSet;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Optional;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

@Service
@Transactional(readOnly = true)
public class TraineeProfileSharingService {
  private static final SecureRandom RANDOM = new SecureRandom();
  private static final String SELECT_SHARE = """
      SELECT p.trainee_id,p.share_token,p.consent_version,p.skill_keys,p.location_visibility,p.open_to_work,p.certificate_id
      FROM trainee_profile_shares p JOIN trainees t USING (trainee_id) JOIN users u ON u.user_id=t.user_id
      JOIN ref_user_status us ON us.user_status_id=u.user_status_id AND us.status_code='ACTIVE'
      WHERE t.deleted_at IS NULL AND u.deleted_at IS NULL
      """;

  private final JdbcTemplate jdbc;
  private final WorkflowSecurityScopeValidator scope;
  private final CareerSkillsService careerSkills;
  private final TraineeConsentService consent;
  private final ObjectMapper mapper;

  public TraineeProfileSharingService(JdbcTemplate jdbc, WorkflowSecurityScopeValidator scope,
      CareerSkillsService careerSkills, TraineeConsentService consent, ObjectMapper mapper) {
    this.jdbc = jdbc;
    this.scope = scope;
    this.careerSkills = careerSkills;
    this.consent = consent;
    this.mapper = mapper;
  }

  public enum Location { HIDDEN, STATE, DISTRICT }
  public enum RoleKind { CURRENT, SEEKING }
  public record ProfileSharePreferences(@NotNull @Size(max = 3) List<@NotBlank @Size(max = 75) String> skillKeys,
                            @NotNull Location location, boolean openToWork, @Positive Long certificateId) {}
  public record SharedProfileSkill(String name, String level, boolean assessed) {}
  public record ProfileShareSkillOption(String key, SharedProfileSkill skill) {}
  public record SharedProfileCertificate(String title, String issuer, LocalDate issuedOn) {}
  public record ProfileShareCertificateOption(long id, SharedProfileCertificate certificate) {}
  public record SharedProfileCard(String name, String role, RoleKind roleKind, String location, boolean openToWork,
                     long completedTraining, List<String> recentTraining, long certificatesEarned,
                     List<SharedProfileSkill> skills, SharedProfileCertificate certificate, boolean documentsVerified) {}
  public record ProfileSharePublication(String token, ProfileSharePreferences preferences) {}
  public record ProfileShareEditor(SharedProfileCard card, String district, String state, List<ProfileShareSkillOption> skillOptions,
                       List<ProfileShareCertificateOption> certificateOptions, boolean canPublish, ProfileSharePublication publication) {}
  private record Saved(long traineeId, String consentVersion, ProfileSharePublication publication) {}
  private record Identity(String name, String district, String state, boolean documentsVerified) {}
  private record TrainingTitle(String title, long completed) {}
  private record Facts(SharedProfileCard card, Identity identity, List<ProfileShareSkillOption> skills, List<ProfileShareCertificateOption> certificates) {}

  public ProfileShareEditor editor() {
    long id = owner();
    String version = activeConsentVersion(id);
    var facts = facts(id);
    var publication = share("p.trainee_id=?", id)
        .filter(saved -> saved.consentVersion().equals(version)).map(Saved::publication).orElse(null);
    return new ProfileShareEditor(facts.card(), facts.identity().district(), facts.identity().state(), facts.skills(),
        facts.certificates(), version != null, publication);
  }

  @Transactional(isolation = Isolation.READ_COMMITTED)
  public ProfileSharePublication publish(ProfileSharePreferences preferences) {
    long id = lockOwner();
    String version = activeConsentVersion(id);
    if (version == null) throw new AccessDeniedException("Enable core data processing consent before sharing your profile.");
    var facts = facts(id);
    if (new HashSet<>(preferences.skillKeys()).size() != preferences.skillKeys().size()
        || !facts.skills().stream().map(ProfileShareSkillOption::key).toList().containsAll(preferences.skillKeys())) {
      throw new BadRequestException("Choose up to three distinct skills from your profile.", "INVALID_PROFILE_SHARE_SKILLS");
    }
    if (preferences.certificateId() != null
        && facts.certificates().stream().noneMatch(item -> preferences.certificateId().equals(item.id()))) {
      throw new BadRequestException("Choose an issued certificate from your profile.", "INVALID_PROFILE_SHARE_CERTIFICATE");
    }
    var existing = share("p.trainee_id=?", id);
    String token = existing.filter(saved -> saved.consentVersion().equals(version))
        .map(saved -> saved.publication().token()).orElseGet(TraineeProfileSharingService::newToken);
    final String skillKeys;
    try {
      skillKeys = mapper.writeValueAsString(preferences.skillKeys());
    } catch (JsonProcessingException e) {
      throw new IllegalStateException("Could not store profile skill selection", e);
    }
    if (existing.isPresent()) {
      jdbc.update("""
          UPDATE trainee_profile_shares SET share_token=?,consent_version=?,skill_keys=?,location_visibility=?,open_to_work=?,certificate_id=?
          WHERE trainee_id=?
          """, token, version, skillKeys, preferences.location().name(), preferences.openToWork(), preferences.certificateId(), id);
    } else {
      jdbc.update("""
          INSERT INTO trainee_profile_shares(trainee_id,share_token,consent_version,skill_keys,location_visibility,open_to_work,certificate_id)
          VALUES (?,?,?,?,?,?,?)
          """, id, token, version, skillKeys, preferences.location().name(), preferences.openToWork(), preferences.certificateId());
    }
    return new ProfileSharePublication(token, preferences);
  }

  @Transactional
  public void revoke() {
    jdbc.update("DELETE FROM trainee_profile_shares WHERE trainee_id=?", lockOwner());
  }

  public Optional<SharedProfileCard> sharedCard(String token) {
    if (token == null || !token.matches("[0-9a-f]{64}")) return Optional.empty();
    return share("p.share_token=?", token)
        .filter(saved -> saved.consentVersion().equals(activeConsentVersion(saved.traineeId())))
        .map(saved -> present(facts(saved.traineeId()), saved.publication().preferences()));
  }

  private static SharedProfileCard present(Facts facts, ProfileSharePreferences preferences) {
    var card = facts.card();
    var options = new LinkedHashMap<String, SharedProfileSkill>();
    facts.skills().forEach(option -> options.put(option.key(), option.skill()));
    var skills = preferences.skillKeys().stream().filter(options::containsKey).map(options::get).toList();
    var certificate = facts.certificates().stream()
        .filter(item -> Long.valueOf(item.id()).equals(preferences.certificateId()))
        .map(ProfileShareCertificateOption::certificate).findFirst().orElse(null);
    var identity = facts.identity();
    String place = switch (preferences.location()) {
      case HIDDEN -> null;
      case STATE -> identity.state();
      case DISTRICT -> identity.district() == null ? identity.state()
          : identity.state() == null ? identity.district() : identity.district() + ", " + identity.state();
    };
    return new SharedProfileCard(card.name(), card.role(), card.roleKind(), place, preferences.openToWork(), card.completedTraining(),
        card.recentTraining(), card.certificatesEarned(), skills, certificate, card.documentsVerified());
  }

  private Facts facts(long id) {
    var identity = jdbc.queryForObject("""
        SELECT CONCAT_WS(' ',t.first_name,NULLIF(t.last_name,'')),d.district_name,s.state_name,%s
        FROM trainees t LEFT JOIN states s ON s.state_id=t.state_id AND s.deleted_at IS NULL
        LEFT JOIN districts d ON d.district_id=t.district_id AND d.state_id=t.state_id AND d.deleted_at IS NULL
        WHERE t.trainee_id=?
        """.formatted(TraineeDocumentService.badgeSql("t.trainee_id")),
        (rs, row) -> new Identity(rs.getString(1), rs.getString(2), rs.getString(3), rs.getBoolean(4)), id);
    var profile = careerSkills.profiles(List.of(id)).get(id);
    String currentRole = currentRole(id);
    String role = currentRole == null ? profile.desiredJobTitle() : currentRole;
    RoleKind kind = role == null ? null : currentRole == null ? RoleKind.SEEKING : RoleKind.CURRENT;
    var training = jdbc.query("""
        SELECT c.course_name,COUNT(*) OVER () completed
        FROM training_enrollments e JOIN courses c USING (course_id) JOIN ref_enrollment_status es USING (enrollment_status_id)
        LEFT JOIN training_batches b USING (batch_id)
        WHERE e.trainee_id=? AND e.deleted_at IS NULL AND es.is_completed_flag=1
        ORDER BY COALESCE(e.actual_completion_date,b.end_date,e.enrollment_date) DESC,e.enrollment_id DESC LIMIT 2
        """, (rs, row) -> new TrainingTitle(rs.getString(1), rs.getLong(2)), id);
    var certificates = jdbc.query("""
        SELECT cert.certification_id,c.course_name,cert.issuing_body,cert.issue_date
        FROM certifications cert JOIN ref_certificate_status cs USING (certificate_status_id)
        JOIN courses c USING (course_id)
        WHERE cert.trainee_id=? AND cert.deleted_at IS NULL AND cs.status_code='ISSUED' AND cert.issue_date<=CURRENT_DATE
        ORDER BY cert.issue_date DESC,cert.certification_id DESC
        """, (rs, row) -> new ProfileShareCertificateOption(rs.getLong(1),
            new SharedProfileCertificate(rs.getString(2), rs.getString(3), rs.getObject(4, LocalDate.class))), id);
    var skillOptions = new LinkedHashMap<String, ProfileShareSkillOption>();
    profile.evidence().stream().sorted(Comparator.comparingInt(CareerSkills.Evidence::rank).reversed()
        .thenComparing(CareerSkills.Evidence::skill)).forEach(evidence -> {
          String key = "catalog:" + evidence.skillId();
          skillOptions.put(key, new ProfileShareSkillOption(key, new SharedProfileSkill(evidence.skill(), evidence.level(), true)));
        });
    profile.skills().stream().sorted(Comparator.comparing(CareerSkills.Skill::rank, Comparator.nullsLast(Comparator.reverseOrder()))
        .thenComparing(CareerSkills.Skill::name)).forEach(reported -> {
          String key = reported.skillId() == null ? "reported:" + digest(reported.name()) : "catalog:" + reported.skillId();
          skillOptions.putIfAbsent(key, new ProfileShareSkillOption(key, new SharedProfileSkill(reported.name(), reported.level(), false)));
        });
    long completed = training.isEmpty() ? 0 : training.get(0).completed();
    return new Facts(new SharedProfileCard(identity.name(), role, kind, null, false, completed, training.stream().map(TrainingTitle::title).toList(),
        certificates.size(), List.of(), null, identity.documentsVerified()), identity, List.copyOf(skillOptions.values()), certificates);
  }

  private String currentRole(long id) {
    var status = CareerRecordStatus.current(jdbc, id, LatestCareerUpdate.find(jdbc, id));
    if (!List.of("WAGE_EMPLOYED", "SELF_EMPLOYED", "APPRENTICE").contains(status.code())) return null;
    return jdbc.query("""
        SELECT COALESCE(NULLIF(TRIM(e.reported_job_title),''),j.job_role_name) role_name
        FROM employment_records e LEFT JOIN job_roles j ON j.job_role_id=e.job_role_id
        JOIN ref_engagement_type et USING (engagement_type_id)
        JOIN ref_employment_spell_status es USING (employment_spell_status_id)
        JOIN ref_record_verification_status v USING (record_verification_status_id)
        JOIN ref_employment_info_source src USING (employment_info_source_id)
        WHERE e.trainee_id=? AND e.deleted_at IS NULL AND e.is_current=1 AND es.is_active_flag=1
          AND v.status_code<>'REJECTED' AND (src.is_self_reported_flag=0 OR v.is_verified_flag=1
            OR (src.source_code='TRAINEE_DECLARATION' AND v.status_code='SELF_REPORTED'))
          AND e.start_date<=CURRENT_DATE AND (e.end_date IS NULL OR e.end_date>=CURRENT_DATE)
          AND NOT EXISTS(SELECT 1 FROM employment_exit_events x JOIN ref_record_verification_status xv USING (record_verification_status_id)
            WHERE x.employment_id=e.employment_id AND x.separation_date<=CURRENT_DATE AND xv.status_code<>'REJECTED')
          AND (CASE WHEN et.is_apprenticeship=1 THEN 'APPRENTICE'
                    WHEN et.is_self_employment=1 THEN 'SELF_EMPLOYED' WHEN et.is_wage_employment=1 THEN 'WAGE_EMPLOYED' END)=?
        HAVING role_name IS NOT NULL ORDER BY e.start_date DESC,e.employment_id DESC LIMIT 1
        """, (rs, row) -> rs.getString(1), id, status.code()).stream().findFirst().orElse(null);
  }

  private Optional<Saved> share(String condition, Object key) {
    return jdbc.query(SELECT_SHARE + " AND " + condition, (rs, row) -> {
      try {
        var selected = mapper.readValue(rs.getString(4), new TypeReference<List<String>>() {});
        var preferences = new ProfileSharePreferences(selected, Location.valueOf(rs.getString(5)), rs.getBoolean(6), rs.getObject(7, Long.class));
        return new Saved(rs.getLong(1), rs.getString(3), new ProfileSharePublication(rs.getString(2), preferences));
      } catch (JsonProcessingException e) {
        throw new IllegalStateException("Could not read profile skill selection", e);
      }
    }, key).stream().findFirst();
  }

  private String activeConsentVersion(long id) {
    if (!consent.hasActiveConsent(id, "DATA_PROCESSING")) return null;
    return jdbc.query("""
        SELECT CONCAT(c.trainee_consent_id, ':', UNIX_TIMESTAMP(c.updated_at))
        FROM trainee_consents c JOIN ref_consent_type ct USING (consent_type_id)
        WHERE c.trainee_id=? AND ct.consent_code='DATA_PROCESSING'
        ORDER BY c.updated_at DESC,c.trainee_consent_id DESC LIMIT 1
        """, (rs, row) -> rs.getString(1), id).stream().findFirst().orElse(null);
  }

  private long owner() {
    return scope.resolveAuthenticatedTrainee().filter(trainee -> trainee.getDeletedAt() == null).map(Trainee::getId)
        .orElseThrow(() -> new ResourceNotFoundException("No trainee profile is linked to this account."));
  }

  private long lockOwner() {
    return jdbc.queryForObject("SELECT trainee_id FROM trainees WHERE trainee_id=? FOR UPDATE", Long.class, owner());
  }

  private static String newToken() {
    byte[] bytes = new byte[32];
    RANDOM.nextBytes(bytes);
    return HexFormat.of().formatHex(bytes);
  }

  private static String digest(String value) {
    try {
      return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8)));
    } catch (NoSuchAlgorithmException e) {
      throw new IllegalStateException("SHA-256 is unavailable", e);
    }
  }
}
