package in.gov.sih.sih26135.service;

import in.gov.sih.sih26135.dto.trainee.TraineeSurvey;
import org.springframework.jdbc.core.JdbcTemplate;

/** Resolves the current outcome from the same career facts that drive document requirements. */
public record CareerRecordStatus(long id, String code, String name, String source) {
  public static CareerRecordStatus current(JdbcTemplate jdbc, long traineeId, TraineeSurvey.CareerUpdate report) {
    String view = report == null ? "vw_trainee_resolved_career_status" : "vw_trainee_effective_career_status";
    return jdbc.queryForObject("""
        SELECT r.employment_status_id,r.status_code,r.status_name,career.status_source
        FROM %s career JOIN ref_employment_status r ON r.employment_status_id=career.status_id
        WHERE career.trainee_id=?
        """.formatted(view), (rs, row) -> new CareerRecordStatus(rs.getLong(1), rs.getString(2), rs.getString(3), rs.getString(4)),
        traineeId);
  }
}
