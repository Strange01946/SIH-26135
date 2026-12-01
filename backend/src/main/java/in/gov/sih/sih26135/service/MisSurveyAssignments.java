package in.gov.sih.sih26135.service;

final class MisSurveyAssignments {
  private MisSurveyAssignments() {}

  static final String EMPLOYMENT_PURPOSES = "(purpose_code='EMPLOYMENT_OUTCOME' OR purpose_code LIKE 'RETENTION_%')";

  // An assignment is actionable under the same scheduling, submission and consent rules as the trainee portal.
  static final String FACTS = """
      , assignment_dates AS (
        SELECT p.purpose_code,
          IF(f.campaign_code LIKE 'SIH-CAREER-AUTO-%','AUTOMATIC','MANUAL') AS source,
          ts.status_code,ts.is_open_flag,t.completed_at,
          GREATEST(t.scheduled_date,COALESCE(t.next_followup_date,t.scheduled_date),
            f.scheduled_start_date,s.scheduled_start_date) AS opens_on,
          LEAST(COALESCE(f.scheduled_end_date,s.scheduled_end_date),
            COALESCE(s.scheduled_end_date,f.scheduled_end_date)) AS closes_on,
          f.deleted_at IS NULL AND fs.status_code='ACTIVE'
            AND s.deleted_at IS NULL AND ss.status_code='OPEN' AS active_window,
          EXISTS (
            SELECT 1 FROM survey_responses r
            JOIN ref_survey_response_status rs USING (survey_response_status_id)
            WHERE r.followup_task_id=t.followup_task_id AND r.trainee_id=t.trainee_id
              AND r.survey_id=s.survey_id AND rs.is_submitted_flag=1 AND r.submitted_at IS NOT NULL
          ) AS submitted,
      """ + LatestCareerUpdate.ACTIVE_CONSENT_SQL + """
          AS allowed
        FROM candidates c JOIN followup_tasks t USING (trainee_id)
        JOIN followup_campaigns f USING (followup_campaign_id)
        JOIN ref_followup_status ts USING (followup_status_id)
        JOIN ref_lifecycle_status fs ON fs.lifecycle_status_id=f.lifecycle_status_id
        JOIN surveys s ON s.survey_id=COALESCE(t.survey_id,f.survey_id)
        JOIN ref_survey_instance_status ss ON ss.survey_instance_status_id=s.survey_instance_status_id
        JOIN ref_survey_purpose p ON p.survey_purpose_id=s.survey_purpose_id
      ), survey_assignments AS (
        SELECT purpose_code,source,submitted,CASE
          WHEN status_code='CANCELLED' THEN 'CANCELLED'
          WHEN submitted OR (status_code='COMPLETED' AND completed_at IS NOT NULL) THEN 'COMPLETED'
          WHEN is_open_flag=1 AND completed_at IS NULL AND active_window AND allowed
            AND (closes_on IS NULL OR closes_on>=GREATEST(opens_on,CURRENT_DATE))
            THEN IF(opens_on<=CURRENT_DATE,'DUE','UPCOMING')
          ELSE 'UNAVAILABLE'
        END AS assignment_state FROM assignment_dates
      )
      """;
}
