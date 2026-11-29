package in.gov.sih.sih26135.service;

final class MisEmploymentOutcomes {
  private MisEmploymentOutcomes() {}

  static final String JOB_HISTORY = """
      , recorded_exits AS (
        SELECT x.* FROM candidates c JOIN employment_exit_events x USING (trainee_id)
        JOIN ref_record_verification_status v USING (record_verification_status_id)
        WHERE x.separation_date<=CURRENT_DATE AND v.status_code<>'REJECTED'
      ), jobs AS (
        SELECT e.employment_id,e.trainee_id,e.enrollment_id,e.start_date,COALESCE(x.separation_date,e.end_date) ends_on,
               e.is_current,st.is_active_flag,e.updated_at,src.source_code,et.is_wage_employment,
               e.starting_salary,e.salary_frequency_id,e.currency_code,
               (src.is_self_reported_flag=0 OR v.is_verified_flag=1
                 OR (src.source_code='TRAINEE_DECLARATION' AND v.status_code='SELF_REPORTED')) AS used_for_status
        FROM candidates c JOIN employment_records e USING (trainee_id)
        JOIN ref_employment_spell_status st USING (employment_spell_status_id)
        JOIN ref_engagement_type et USING (engagement_type_id)
        JOIN ref_employment_info_source src USING (employment_info_source_id)
        JOIN ref_record_verification_status v USING (record_verification_status_id)
        LEFT JOIN recorded_exits x ON x.employment_id=e.employment_id AND x.trainee_id=e.trainee_id
        WHERE e.deleted_at IS NULL AND v.status_code<>'REJECTED' AND e.start_date<=CURRENT_DATE
          AND (et.is_wage_employment=1 OR et.is_self_employment=1 OR et.is_apprenticeship=1)
      )
      """;

  // MIS attributes an employment outcome to the primary training enrollment.
  static String wageJobs(String cohort) {
    return """
        wage_jobs AS (
          SELECT v.enrollment_id,e.trainee_id,e.employment_id,e.start_date,
                 COALESCE(x.separation_date,e.end_date) AS ends_on
          FROM %1$s v JOIN employment_records e ON e.enrollment_id=v.enrollment_id AND e.trainee_id=v.trainee_id
          JOIN ref_engagement_type et ON et.engagement_type_id=e.engagement_type_id AND et.is_wage_employment=1
          JOIN ref_employment_spell_status st ON st.employment_spell_status_id=e.employment_spell_status_id
          JOIN ref_record_verification_status vr ON vr.record_verification_status_id=e.record_verification_status_id
          LEFT JOIN employment_exit_events x ON x.employment_id=e.employment_id AND x.trainee_id=e.trainee_id
            AND x.record_verification_status_id IN (SELECT record_verification_status_id
              FROM ref_record_verification_status WHERE status_code<>'REJECTED')
          WHERE e.deleted_at IS NULL AND vr.status_code<>'REJECTED'
            AND e.start_date BETWEEN v.completed_on AND CURRENT_DATE
            AND (x.separation_date IS NOT NULL OR e.end_date IS NOT NULL OR st.is_active_flag=1)
        )
        """.formatted(cohort);
  }
}
