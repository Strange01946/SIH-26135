package in.gov.sih.sih26135.service;

import in.gov.sih.sih26135.dto.request.AnalyticsFilterCriteria;
import in.gov.sih.sih26135.repository.analytics.util.AnalyticsQueryFilterBuilder;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

record MisReportingCohort(String sql, List<Object> parameters, boolean trainingFiltered) {
  static MisReportingCohort from(AnalyticsFilterCriteria criteria) {
    var enrollment = AnalyticsQueryFilterBuilder.buildEnrollmentFactPredicates(criteria, "v");
    boolean trainingFilter = criteria.getCourseId() != null || criteria.getProgramId() != null
        || criteria.getSectorId() != null || criteria.getSchemeId() != null
        || criteria.resolveEffectiveStartDate() != null || criteria.resolveEffectiveEndDate() != null;
    String gender = criteria.resolveGenderCode();
    var parameters = new ArrayList<>(enrollment.getParameters());
    Collections.addAll(parameters, criteria.getStateId(), criteria.getStateId(),
        criteria.getDistrictId(), criteria.getDistrictId(), gender, gender);
    String sql = """
        WITH selected_training AS (
          SELECT v.enrollment_id,v.trainee_id,v.enrollment_date,v.batch_id,v.provider_id,v.course_id,
                 v.trainee_district_id,v.enrollment_status_code,
                 CASE WHEN v.is_completed_flag=1 THEN COALESCE(v.actual_completion_date,b.end_date) END completed_on
          FROM vw_enrollment_outcome_fact v LEFT JOIN training_batches b USING (batch_id)
          WHERE v.enrollment_date<=CURRENT_DATE
        """ + enrollment.getSqlFragment() + """
        ), candidates AS (
          SELECT t.trainee_id,s.status_code AS profile_status
          FROM trainees t JOIN ref_gender g USING (gender_id)
          JOIN ref_employment_status s ON s.employment_status_id=t.current_employment_status_id
          WHERE t.deleted_at IS NULL AND (? IS NULL OR t.state_id=?)
            AND (? IS NULL OR t.district_id=?) AND (? IS NULL OR g.gender_code=?)
        """ + (trainingFilter ? """
            AND EXISTS (SELECT 1 FROM selected_training p WHERE p.trainee_id=t.trainee_id)
        """ : "") + ")";
    return new MisReportingCohort(sql, parameters, trainingFilter);
  }

  Object[] arguments(Object... extra) {
    var arguments = new ArrayList<>(parameters);
    Collections.addAll(arguments, extra);
    return arguments.toArray();
  }
}
