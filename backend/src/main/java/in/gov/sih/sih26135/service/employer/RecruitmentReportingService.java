package in.gov.sih.sih26135.service.employer;

import in.gov.sih.sih26135.dto.employer.Recruitment;
import in.gov.sih.sih26135.dto.request.AnalyticsFilterCriteria;
import in.gov.sih.sih26135.repository.analytics.util.AnalyticsQueryFilterBuilder;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class RecruitmentReportingService {
  private static final String APPLICATION_COHORT = """
      WITH source AS (
        SELECT a.job_application_id,a.trainee_id,a.applied_date enrollment_date,a.job_posting_id,
          t.state_id trainee_state_id,t.district_id trainee_district_id,e.course_id,e.program_id,pr.scheme_id,
          x.status,o.accepted_at_utc,o.deadline_utc
        FROM recruitment_applications x JOIN job_applications a USING(job_application_id)
        JOIN trainees t USING(trainee_id) JOIN job_postings p USING(job_posting_id)
        LEFT JOIN job_recruitment_offers o USING(job_application_id)
        LEFT JOIN training_enrollments e ON e.enrollment_id=a.enrollment_id AND e.deleted_at IS NULL
        LEFT JOIN programs pr ON pr.program_id=e.program_id
        WHERE p.deleted_at IS NULL AND t.deleted_at IS NULL
      ), cohort AS (SELECT * FROM source v WHERE 1=1
      """;
  private final JdbcTemplate jdbc;

  public RecruitmentReportingService(JdbcTemplate jdbc) {
    this.jdbc = jdbc;
  }

  @Transactional(readOnly = true)
  public Recruitment.Counts report(AnalyticsFilterCriteria criteria) {
    var filters = AnalyticsQueryFilterBuilder.buildEnrollmentFactPredicates(criteria, "v");
    var sql = APPLICATION_COHORT + filters.getSqlFragment() + ") ";
    Object[] args = filters.getParameters().toArray();
    var rounds = jdbc.query(sql + """
        SELECT r.round_name,COALESCE(SUM(o.outcome='PASSED'),0),COALESCE(SUM(o.outcome='REJECTED'),0),
          COALESCE(SUM(o.outcome='WITHDRAWN'),0),COALESCE(SUM(o.outcome='NO_SHOW'),0)
        FROM cohort c JOIN job_round_outcomes o USING(job_application_id)
        JOIN job_selection_rounds r ON r.job_posting_id=c.job_posting_id AND r.round_number=o.round_number
        GROUP BY r.round_number,r.round_name ORDER BY r.round_number,r.round_name
        """, (rs, row) -> new Recruitment.RoundCount(rs.getString(1), rs.getLong(2), rs.getLong(3), rs.getLong(4), rs.getLong(5)), args);
    return jdbc.queryForObject(sql + """
        SELECT COUNT(*),COUNT(deadline_utc),COUNT(accepted_at_utc),COALESCE(SUM(status='JOINED'),0),
          COALESCE(SUM(status='OFFERED' AND deadline_utc<=UTC_TIMESTAMP()),0)
        FROM cohort
        """, (rs, row) -> new Recruitment.Counts(rs.getLong(1), rs.getLong(2), rs.getLong(3), rs.getLong(4), rs.getLong(5), rounds), args);
  }
}
