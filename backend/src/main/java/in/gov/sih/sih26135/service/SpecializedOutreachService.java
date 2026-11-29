package in.gov.sih.sih26135.service;

import in.gov.sih.sih26135.dto.request.AnalyticsFilterCriteria;
import java.util.List;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@Transactional(readOnly = true)
public class SpecializedOutreachService {
  public record SpecializedOutreach(List<OutreachAssignmentCounts> followups, List<OutreachSurveyCounts> surveys,
                                     VerificationRequestCounts requests, DirectJobRecordCounts directJobs,
                                     List<CurrentVerificationMethodCounts> methods) {}
  public record OutreachAssignmentCounts(String source, long scheduled, long due, long upcoming, long completed,
                                          long unavailable, long cancelled) {}
  public record OutreachSurveyCounts(String purposeCode, String purpose, long assigned, long due,
                                      long assignedSubmitted, long directSubmitted) {}
  public record VerificationRequestCounts(long open, long overdue, long verified, long rejected,
                                           long otherOutcomes, long closedWithoutOutcome) {}
  public record DirectJobRecordCounts(long traineeReported, long employerConfirmed) {}
  public record CurrentVerificationMethodCounts(String methodCode, String method, long recorded, long verified,
                                                long rejected, long other, long withEvidence) {}

  private static final String JOB_RECORDS = """
      , job_records AS (
        SELECT e.employment_id,e.trainee_id,src.source_code,v.status_code,v.is_verified_flag
        FROM candidates c JOIN employment_records e USING (trainee_id)
        JOIN ref_employment_info_source src USING (employment_info_source_id)
        JOIN ref_record_verification_status v USING (record_verification_status_id)
        WHERE e.deleted_at IS NULL AND e.start_date<=CURRENT_DATE
      )
      """;

  private final JdbcTemplate jdbc;

  public SpecializedOutreachService(JdbcTemplate jdbc) {
    this.jdbc = jdbc;
  }

  public SpecializedOutreach report(AnalyticsFilterCriteria criteria) {
    var cohort = MisReportingCohort.from(criteria);
    return new SpecializedOutreach(assignments(cohort), surveys(cohort), requests(cohort), directJobs(cohort), methods(cohort));
  }

  private List<OutreachAssignmentCounts> assignments(MisReportingCohort cohort) {
    return jdbc.query(cohort.sql() + MisSurveyAssignments.FACTS + """
        , sources AS (SELECT 'AUTOMATIC' source UNION ALL SELECT 'MANUAL')
        SELECT s.source,COUNT(IF(a.assignment_state<>'CANCELLED',1,NULL)),
          COALESCE(SUM(a.assignment_state='DUE'),0),COALESCE(SUM(a.assignment_state='UPCOMING'),0),
          COALESCE(SUM(a.assignment_state='COMPLETED'),0),COALESCE(SUM(a.assignment_state='UNAVAILABLE'),0),
          COALESCE(SUM(a.assignment_state='CANCELLED'),0)
        FROM sources s LEFT JOIN survey_assignments a ON a.source=s.source AND
        """ + MisSurveyAssignments.EMPLOYMENT_PURPOSES + """
        GROUP BY s.source ORDER BY s.source
        """, (rs, row) -> new OutreachAssignmentCounts(rs.getString(1), rs.getLong(2), rs.getLong(3), rs.getLong(4),
            rs.getLong(5), rs.getLong(6), rs.getLong(7)), cohort.arguments(LatestCareerUpdate.CONSENT_CODE));
  }

  private List<OutreachSurveyCounts> surveys(MisReportingCohort cohort) {
    return jdbc.query(cohort.sql() + MisSurveyAssignments.FACTS + """
        , counts AS (
          SELECT purpose_code,COUNT(*) assigned,SUM(assignment_state='DUE') due,
            SUM(submitted) assigned_submitted,0 direct_submitted
          FROM survey_assignments WHERE assignment_state<>'CANCELLED' GROUP BY purpose_code
          UNION ALL
          SELECT p.purpose_code,0,0,0,COUNT(*)
          FROM candidates c JOIN survey_responses r USING (trainee_id)
          JOIN surveys s USING (survey_id) JOIN ref_survey_purpose p USING (survey_purpose_id)
          JOIN ref_survey_response_status rs USING (survey_response_status_id)
          WHERE r.followup_task_id IS NULL AND s.deleted_at IS NULL AND rs.is_submitted_flag=1
            AND r.submitted_at IS NOT NULL
          GROUP BY p.purpose_code
        )
        SELECT p.purpose_code,p.purpose_name,SUM(c.assigned),SUM(c.due),SUM(c.assigned_submitted),SUM(c.direct_submitted)
        FROM counts c JOIN ref_survey_purpose p USING (purpose_code)
        GROUP BY p.purpose_code,p.purpose_name,p.sort_order ORDER BY p.sort_order,p.purpose_code
        """, (rs, row) -> new OutreachSurveyCounts(rs.getString(1), rs.getString(2), rs.getLong(3), rs.getLong(4),
            rs.getLong(5), rs.getLong(6)), cohort.arguments(LatestCareerUpdate.CONSENT_CODE));
  }

  private VerificationRequestCounts requests(MisReportingCohort cohort) {
    return jdbc.queryForObject(cohort.sql() + JOB_RECORDS + """
        SELECT SUM(rs.is_open_flag=1 AND v.employment_verification_id IS NULL),
          SUM(rs.is_open_flag=1 AND v.employment_verification_id IS NULL AND r.due_at<CURRENT_TIMESTAMP),
          SUM(vs.is_verified_flag=1),SUM(vs.status_code='REJECTED'),
          SUM(v.employment_verification_id IS NOT NULL AND vs.is_verified_flag=0 AND vs.status_code<>'REJECTED'),
          SUM(rs.is_open_flag=0 AND v.employment_verification_id IS NULL)
        FROM job_records j JOIN employment_verification_requests r
          ON r.employment_id=j.employment_id AND r.trainee_id=j.trainee_id
        JOIN ref_employment_verification_request_status rs USING (employment_verification_request_status_id)
        LEFT JOIN employment_verifications v ON v.employment_verification_request_id=r.employment_verification_request_id
          AND v.employment_id=j.employment_id AND v.trainee_id=j.trainee_id
        LEFT JOIN ref_record_verification_status vs ON vs.record_verification_status_id=v.record_verification_status_id
        """, (rs, row) -> new VerificationRequestCounts(rs.getLong(1), rs.getLong(2), rs.getLong(3), rs.getLong(4),
            rs.getLong(5), rs.getLong(6)), cohort.arguments());
  }

  private DirectJobRecordCounts directJobs(MisReportingCohort cohort) {
    return jdbc.queryForObject(cohort.sql() + JOB_RECORDS + """
        SELECT SUM(j.source_code='TRAINEE_DECLARATION' AND j.status_code='SELF_REPORTED'),
               SUM(j.source_code='EMPLOYER_CONFIRMATION' AND j.is_verified_flag=1)
        FROM job_records j WHERE NOT EXISTS (
          SELECT 1 FROM employment_verification_requests r
          WHERE r.employment_id=j.employment_id AND r.trainee_id=j.trainee_id
        )
        """, (rs, row) -> new DirectJobRecordCounts(rs.getLong(1), rs.getLong(2)), cohort.arguments());
  }

  private List<CurrentVerificationMethodCounts> methods(MisReportingCohort cohort) {
    return jdbc.query(cohort.sql() + JOB_RECORDS + """
        SELECT m.method_code,m.method_name,COUNT(*),SUM(vs.is_verified_flag=1),SUM(vs.status_code='REJECTED'),
          SUM(vs.is_verified_flag=0 AND vs.status_code<>'REJECTED'),
          SUM(EXISTS(SELECT 1 FROM employment_verification_evidence e
            WHERE e.employment_verification_id=v.employment_verification_id))
        FROM job_records j JOIN employment_verifications v ON v.employment_id=j.employment_id AND v.trainee_id=j.trainee_id
        JOIN ref_record_verification_status vs ON vs.record_verification_status_id=v.record_verification_status_id
        JOIN ref_employment_verification_method m USING (employment_verification_method_id)
        WHERE v.is_current=1
        GROUP BY m.method_code,m.method_name,m.sort_order ORDER BY m.sort_order,m.method_code
        """, (rs, row) -> new CurrentVerificationMethodCounts(rs.getString(1), rs.getString(2), rs.getLong(3),
            rs.getLong(4), rs.getLong(5), rs.getLong(6), rs.getLong(7)), cohort.arguments());
  }
}
