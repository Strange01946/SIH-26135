package in.gov.sih.sih26135.service.employer;

import in.gov.sih.sih26135.dto.employer.Recruitment;
import in.gov.sih.sih26135.exception.ConflictException;
import in.gov.sih.sih26135.exception.ResourceNotFoundException;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.List;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

@Component
class RecruitmentDiscovery {
  // Filter eligibility and rank in MySQL. Only the selected rows get an employment-history projection.
  private static final String SHORTLIST = """
      WITH target AS (SELECT job_posting_id,education_level_id FROM job_recruitments WHERE job_posting_id=?),
      requirements AS (
        SELECT 'catalog' AS kind,s.skill_id AS requirement_id,COALESCE(alias.skill_id,s.skill_id) AS skill_id,
               s.skill_name COLLATE utf8mb4_0900_ai_ci AS skill_name,l.level_rank
        FROM target JOIN job_posting_skills ps USING(job_posting_id) JOIN skills s USING(skill_id)
        JOIN skill_levels l ON l.skill_level_id=ps.required_skill_level_id
        LEFT JOIN career_skill_aliases alias ON alias.alias=s.skill_name
        UNION ALL
        SELECT 'custom',ps.custom_skill_id,COALESCE(alias.skill_id,s.skill_id),ps.skill_name COLLATE utf8mb4_0900_ai_ci,l.level_rank
        FROM target JOIN job_posting_custom_skills ps USING(job_posting_id)
        JOIN skill_levels l ON l.skill_level_id=ps.required_skill_level_id
        LEFT JOIN career_skill_aliases alias ON alias.alias=ps.skill_name COLLATE utf8mb4_0900_ai_ci
        LEFT JOIN skills s ON s.skill_name=ps.skill_name COLLATE utf8mb4_0900_ai_ci AND s.deleted_at IS NULL AND s.lifecycle_status_id=1
      ), wanted AS (
        SELECT kind,requirement_id,skill_id,skill_name,level_rank FROM requirements
        UNION DISTINCT
        SELECT r.kind,r.requirement_id,alt.alternative_skill_id,r.skill_name,r.level_rank
        FROM requirements r JOIN career_skill_alternatives alt ON alt.skill_id=r.skill_id
      ), eligible AS (
        SELECT t.trainee_id,CONCAT_WS(' ',t.first_name,t.middle_name,t.last_name) AS name,actual.education_name
        FROM trainee_open_to_work opt JOIN trainees t USING(trainee_id) JOIN users u USING(user_id)
        JOIN ref_user_status us USING(user_status_id) CROSS JOIN target p
        LEFT JOIN ref_education_level actual ON actual.education_level_id=t.education_level_id
        LEFT JOIN ref_education_level required ON required.education_level_id=p.education_level_id
        WHERE t.deleted_at IS NULL AND u.deleted_at IS NULL AND us.status_code='ACTIVE' AND (? IS NULL OR t.trainee_id=?)
          AND actual.education_level_id IS NOT NULL
          AND (required.education_level_id IS NULL OR actual.education_level_id=required.education_level_id
            OR (actual.education_code<>'OTHER' AND required.education_code<>'OTHER' AND actual.sort_order>=required.sort_order))
          AND NOT EXISTS (SELECT 1 FROM job_applications a WHERE a.trainee_id=t.trainee_id AND a.job_posting_id=p.job_posting_id)
          AND 2=(SELECT COUNT(*) FROM ref_consent_type ct JOIN trainee_consents c ON c.trainee_consent_id=(
                SELECT latest.trainee_consent_id FROM trainee_consents latest
                WHERE latest.trainee_id=t.trainee_id AND latest.consent_type_id=ct.consent_type_id
                ORDER BY COALESCE(latest.updated_at,latest.created_at) DESC,latest.trainee_consent_id DESC LIMIT 1)
              JOIN ref_consent_status cs USING(consent_status_id)
              WHERE ct.consent_code IN ('EMPLOYER_SHARING','DATA_PROCESSING') AND cs.status_code='GRANTED'
                AND (c.granted_at IS NULL OR c.granted_at<=CURRENT_TIMESTAMP)
                AND (c.revoked_at IS NULL OR c.revoked_at>CURRENT_TIMESTAMP)
                AND (c.expires_at IS NULL OR c.expires_at>CURRENT_TIMESTAMP))
      ), assessed AS (
        SELECT ev.trainee_id,COALESCE(alias.skill_id,ev.skill_id) AS skill_id,l.level_rank,ev.observed_at,'ASSESSMENT' AS source
        FROM eligible JOIN trainee_skill_evidence ev USING(trainee_id)
        JOIN assessments a USING(assessment_id) JOIN skills s ON s.skill_id=ev.skill_id
        JOIN skill_levels l USING(skill_level_id) LEFT JOIN career_skill_aliases alias ON alias.alias=s.skill_name
        WHERE a.deleted_at IS NULL AND s.deleted_at IS NULL
        UNION ALL
        SELECT g.trainee_id,COALESCE(alias.skill_id,g.skill_id),l.level_rank,g.updated_at,'SKILL_GAP'
        FROM eligible JOIN skill_gaps g USING(trainee_id) JOIN skills s ON s.skill_id=g.skill_id
        JOIN skill_levels l ON l.skill_level_id=g.observed_skill_level_id LEFT JOIN career_skill_aliases alias ON alias.alias=s.skill_name
        WHERE g.is_current=1 AND s.deleted_at IS NULL
      ), latest_assessed AS (
        SELECT *,ROW_NUMBER() OVER(PARTITION BY trainee_id,skill_id ORDER BY observed_at DESC,source,level_rank DESC) AS newest
        FROM assessed
      ), reported AS (
        SELECT p.trainee_id,p.skill_name,COALESCE(alias.skill_id,p.skill_id,exact_name.skill_id) AS skill_id,l.level_rank
        FROM eligible JOIN trainee_skills p USING(trainee_id) JOIN skill_levels l USING(skill_level_id)
        LEFT JOIN skills s ON s.skill_id=p.skill_id
        LEFT JOIN career_skill_aliases alias ON alias.alias=COALESCE(s.skill_name,p.skill_name)
        LEFT JOIN skills exact_name ON p.skill_id IS NULL AND exact_name.skill_name=p.skill_name AND exact_name.deleted_at IS NULL
      ), qualifying AS (
        SELECT a.trainee_id,w.kind,w.requirement_id,1 AS assessed FROM latest_assessed a JOIN wanted w ON w.skill_id=a.skill_id
        WHERE a.newest=1 AND a.level_rank>=w.level_rank
        UNION ALL
        SELECT r.trainee_id,w.kind,w.requirement_id,0 FROM reported r JOIN wanted w ON w.skill_id=r.skill_id
          OR (w.kind='custom' AND w.skill_id IS NULL AND TRIM(r.skill_name)=TRIM(w.skill_name))
        WHERE r.level_rank>=w.level_rank
      ), distinct_matches AS (
        SELECT trainee_id,kind,requirement_id,MAX(assessed) AS assessed FROM qualifying GROUP BY trainee_id,kind,requirement_id
      ), matched AS (
        SELECT trainee_id,COUNT(*) AS matched_skills,SUM(assessed) AS assessed_matches
        FROM distinct_matches GROUP BY trainee_id HAVING COUNT(*)*10>=(SELECT COUNT(*)*7 FROM requirements)
      ), credentials AS (
        SELECT c.trainee_id,COUNT(*) AS certificates,MAX(COALESCE(ar.score_percentage,100*ar.obtained_score/NULLIF(ar.maximum_score,0))) AS best_score
        FROM matched JOIN certifications c USING(trainee_id) JOIN ref_certificate_status cs USING(certificate_status_id)
        LEFT JOIN assessment_results ar USING(assessment_result_id)
        LEFT JOIN trainee_assessments ta USING(trainee_assessment_id)
        WHERE c.deleted_at IS NULL AND cs.status_code='ISSUED' AND c.issue_date<=CURRENT_DATE
          AND (EXISTS(SELECT 1 FROM course_skills sk JOIN wanted w USING(skill_id) WHERE sk.course_id=c.course_id)
            OR EXISTS(SELECT 1 FROM trainee_skill_evidence ev JOIN wanted w USING(skill_id)
                      WHERE ev.assessment_id=ta.assessment_id AND ev.trainee_id=c.trainee_id))
        GROUP BY c.trainee_id
      )
      SELECT m.trainee_id,e.name,e.education_name,ROUND(100*m.matched_skills/(SELECT COUNT(*) FROM requirements),2),
             m.matched_skills,(SELECT COUNT(*) FROM requirements),m.assessed_matches,COALESCE(c.certificates,0),c.best_score,i.status
      FROM matched m JOIN eligible e USING(trainee_id) LEFT JOIN credentials c USING(trainee_id)
      LEFT JOIN recruitment_invitations i ON i.trainee_id=m.trainee_id AND i.job_posting_id=(SELECT job_posting_id FROM target)
      ORDER BY m.matched_skills DESC,COALESCE(c.certificates,0) DESC,c.best_score DESC,m.trainee_id LIMIT 25
      """;

  private final JdbcTemplate jdbc;

  RecruitmentDiscovery(JdbcTemplate jdbc) { this.jdbc = jdbc; }

  boolean available(long trainee) {
    return Boolean.TRUE.equals(jdbc.queryForObject("SELECT EXISTS(SELECT 1 FROM trainee_open_to_work WHERE trainee_id=?)", Boolean.class, trainee));
  }

  void setAvailable(long trainee, boolean available) {
    if (available) jdbc.update("INSERT INTO trainee_open_to_work(trainee_id) VALUES(?) ON DUPLICATE KEY UPDATE enabled_at=enabled_at", trainee);
    else jdbc.update("DELETE FROM trainee_open_to_work WHERE trainee_id=?", trainee);
  }

  List<Recruitment.Match> shortlist(long posting, Long onlyTrainee) {
    return jdbc.query(SHORTLIST, (rs, row) -> new Recruitment.Match(rs.getLong(1), rs.getString(2), rs.getString(3),
        rs.getBigDecimal(4), rs.getInt(5), rs.getInt(6), rs.getInt(7), rs.getInt(8), rs.getBigDecimal(9), rs.getString(10),
        onlyTrainee == null ? history(rs.getLong(1)) : List.of()), posting, onlyTrainee, onlyTrainee);
  }

  List<Recruitment.WorkHistory> history(long trainee) {
    return jdbc.query("""
        SELECT COALESCE(NULLIF(e.reported_job_title,''),r.job_role_name),COALESCE(NULLIF(e.reported_employer_name,''),o.employer_name),
          NULLIF(CONCAT_WS(', ',d.district_name,s.state_name),''),e.start_date,e.end_date,src.is_self_reported_flag
        FROM employment_records e LEFT JOIN job_roles r ON r.job_role_id=e.job_role_id
        LEFT JOIN employers o ON o.employer_id=e.employer_id
        LEFT JOIN states s ON s.state_id=e.work_state_id LEFT JOIN districts d ON d.district_id=e.work_district_id
        JOIN ref_employment_info_source src ON src.employment_info_source_id=e.employment_info_source_id
        JOIN ref_record_verification_status v ON v.record_verification_status_id=e.record_verification_status_id
        WHERE e.trainee_id=? AND e.deleted_at IS NULL AND e.start_date<=CURRENT_DATE AND v.status_code<>'REJECTED'
          AND (src.is_self_reported_flag=0 OR v.is_verified_flag=1 OR (src.source_code='TRAINEE_DECLARATION' AND v.status_code='SELF_REPORTED'))
        ORDER BY e.start_date DESC,e.employment_id DESC
        """, (rs, row) -> new Recruitment.WorkHistory(rs.getString(1), rs.getString(2), rs.getString(3),
        rs.getObject(4, LocalDate.class), rs.getObject(5, LocalDate.class), rs.getBoolean(6)), trainee);
  }

  void invite(long posting, long trainee) {
    var match = shortlist(posting, trainee).stream().findFirst().orElseThrow(() ->
        new ConflictException("This trainee is no longer eligible for an invitation.", "INVITATION_INELIGIBLE"));
    if (match.invitationStatus() != null) throw new ConflictException("An invitation already exists.", "INVITATION_EXISTS");
    jdbc.update("INSERT INTO recruitment_invitations(job_posting_id,trainee_id,invited_at) VALUES (?,?,UTC_TIMESTAMP(6))", posting, trainee);
  }

  List<InboxItem> inbox(long trainee) {
    return jdbc.query("""
        SELECT i.invitation_id,i.job_posting_id,i.status,i.invited_at FROM recruitment_invitations i
        JOIN job_postings p USING(job_posting_id) JOIN employers e USING(employer_id)
        WHERE i.trainee_id=? AND p.deleted_at IS NULL AND e.deleted_at IS NULL ORDER BY i.invitation_id DESC
        """, (rs, row) -> new InboxItem(rs.getLong(1), rs.getLong(2),rs.getString(3),
        rs.getObject(4, LocalDateTime.class).toInstant(ZoneOffset.UTC)), trainee);
  }

  void requirePending(long invitation, long posting, long trainee) {
    if (jdbc.query("""
        SELECT invitation_id FROM recruitment_invitations WHERE invitation_id=? AND job_posting_id=? AND trainee_id=? AND status='PENDING' FOR UPDATE
        """, (rs, row) -> rs.getLong(1), invitation, posting, trainee).isEmpty()) {
      throw new ResourceNotFoundException("Pending invitation not found.");
    }
  }

  void decline(long invitation, long trainee) {
    if (jdbc.update("""
        UPDATE recruitment_invitations SET status='DECLINED',responded_at=UTC_TIMESTAMP(6)
        WHERE invitation_id=? AND trainee_id=? AND status='PENDING'
        """, invitation, trainee) != 1) {
      throw new ResourceNotFoundException("Pending invitation not found.");
    }
  }

  void applicationSubmitted(long posting, long trainee) {
    jdbc.update("""
        UPDATE recruitment_invitations SET status='ACCEPTED',responded_at=UTC_TIMESTAMP(6)
        WHERE job_posting_id=? AND trainee_id=? AND status='PENDING'
        """, posting, trainee);
  }

  record InboxItem(long id, long posting, String status, Instant invitedAt) {}
}
