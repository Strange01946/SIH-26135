package in.gov.sih.sih26135.service;

import in.gov.sih.sih26135.exception.BadRequestException;
import in.gov.sih.sih26135.exception.ConflictException;
import org.springframework.jdbc.core.JdbcTemplate;

/** Serializes officer appointments on their existing state or district row. */
public final class PrivilegedUserSlots {
  private PrivilegedUserSlots() {}

  public static boolean holdsOffice(Long statusId) {
    // A locked account can become active again when its login lock expires.
    return Long.valueOf(2L).equals(statusId) || Long.valueOf(3L).equals(statusId);
  }

  public static void requireVacancy(JdbcTemplate jdbc, String role, Long stateId, Long districtId, long exceptUser) {
    boolean stateOffice = "state_admin".equals(role);
    if (stateId == null || (stateOffice ? districtId != null : districtId == null)) {
      throw new BadRequestException(stateOffice ? "Select a state or union territory for the State Admin."
          : "Select a state and district for the District Officer.", "OFFICE_JURISDICTION_REQUIRED");
    }
    String lock = stateOffice ? "SELECT state_id FROM states WHERE state_id=? FOR UPDATE"
        : "SELECT district_id FROM districts WHERE district_id=? FOR UPDATE";
    long locationId = stateOffice ? stateId : districtId;
    jdbc.queryForList(lock, Long.class, locationId);
    ActiveGeography.validate(jdbc, stateId, districtId);
    String location = stateOffice ? "u.state_id" : "u.district_id";
    boolean occupied = Boolean.TRUE.equals(jdbc.queryForObject("""
        SELECT EXISTS (
          SELECT 1 FROM users u JOIN user_roles ur USING (user_id) JOIN roles r USING (role_id)
          WHERE r.role_code=? AND u.deleted_at IS NULL AND u.user_status_id IN (2,3)
            AND u.user_id<>? AND %s=?
        )
        """.formatted(location), Boolean.class, role, exceptUser, locationId));
    if (occupied) {
      throw new ConflictException(stateOffice ? "This state already has a State Admin."
          : "This district already has a District Officer.", "OFFICE_ALREADY_ASSIGNED");
    }
  }
}
