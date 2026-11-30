package in.gov.sih.sih26135.service;

import in.gov.sih.sih26135.dto.employer.EmployerPortal.EmploymentChange;
import in.gov.sih.sih26135.dto.employer.EmployerPortal.EmploymentChangeType;
import in.gov.sih.sih26135.dto.response.EmploymentRecordResponse;
import in.gov.sih.sih26135.exception.BadRequestException;
import in.gov.sih.sih26135.exception.ConflictException;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

@Service
public class EmploymentUpdatesService {
  private final JdbcTemplate jdbc;
  private final AuditLogService audit;

  public EmploymentUpdatesService(JdbcTemplate jdbc, AuditLogService audit) {
    this.jdbc = jdbc;
    this.audit = audit;
  }

  @Transactional(propagation = Propagation.MANDATORY)
  public void record(EmploymentRecordResponse job, long employerUserId, EmploymentChange change) {
    var date = change.effectiveDate();
    if (date.isBefore(job.startDate()) || date.isAfter(LocalDate.now(ZoneId.of("Asia/Kolkata")))) {
      throw new BadRequestException("Choose an effective date between the joining date and today.", "INVALID_EMPLOYMENT_UPDATE_DATE");
    }
    boolean locationChange = change.type() == EmploymentChangeType.LOCATION_CHANGE;
    var latest = jdbc.queryForObject("""
        SELECT MAX(effective_date) FROM employment_updates WHERE employment_id=? AND (change_type='LOCATION_CHANGE')=?
        """, LocalDate.class, job.id(), locationChange);
    if (latest != null && date.isBefore(latest)) {
      throw new ConflictException("The effective date must be on or after the most recent change of this kind.",
          "EMPLOYMENT_UPDATE_OUT_OF_ORDER");
    }

    String prior;
    String next;
    String title = clean(change.jobTitle());
    if (locationChange) {
      if (change.stateId() == null || change.districtId() == null || title != null) {
        throw new BadRequestException("Select a state and district for the new work location.", "INVALID_EMPLOYMENT_LOCATION");
      }
      ActiveGeography.validate(jdbc, change.stateId(), change.districtId());
      if (change.stateId().equals(job.workStateId()) && change.districtId().equals(job.workDistrictId())) {
        throw new ConflictException("This is already the recorded work location.", "EMPLOYMENT_LOCATION_UNCHANGED");
      }
      prior = location(job.workStateId(), job.workDistrictId());
      next = location(change.stateId(), change.districtId());
      jdbc.update("""
          UPDATE employment_records SET work_state_id=?,work_district_id=?,work_location_id=NULL WHERE employment_id=?
          """, change.stateId(), change.districtId(), job.id());
    } else {
      if (title == null || change.stateId() != null || change.districtId() != null) {
        throw new BadRequestException("Enter the new job title for this change.", "INVALID_EMPLOYMENT_TITLE");
      }
      prior = job.jobRoleName();
      next = title;
      if (next.equals(clean(prior))) {
        throw new ConflictException("This is already the recorded job title.", "EMPLOYMENT_TITLE_UNCHANGED");
      }
      jdbc.update("UPDATE employment_records SET reported_job_title=? WHERE employment_id=?", next, job.id());
    }

    jdbc.update("""
        INSERT INTO employment_updates (employment_id,change_type,effective_date,previous_value,new_value,message,recorded_by_user_id)
        VALUES (?,?,?,?,?,?,?)
        """, job.id(), change.type().name(), date, prior, next, clean(change.message()), employerUserId);
    audit.recordStateChange("UPDATE", "EmploymentRecord", job.id(), "Employer updated employment details",
        prior == null ? null : Map.of("value", prior), Map.of("type", change.type().name(), "value", next, "effectiveDate", date.toString()),
        List.of());
  }

  @Transactional(readOnly = true)
  public Map<Long, Details> forTrainee(long traineeId, List<Long> employmentIds) {
    if (employmentIds.isEmpty()) return Map.of();
    String placeholders = String.join(",", Collections.nCopies(employmentIds.size(), "?"));
    List<Object> args = new ArrayList<>();
    args.add(traineeId);
    args.addAll(employmentIds);
    return jdbc.query("""
        SELECT e.employment_id,NULLIF(CONCAT_WS(', ',d.district_name,s.state_name),'') AS location,
          u.employment_update_id,u.change_type,u.effective_date,u.previous_value,u.new_value,u.message
        FROM employment_records e
        LEFT JOIN states s ON s.state_id=e.work_state_id
        LEFT JOIN districts d ON d.district_id=e.work_district_id
        LEFT JOIN employment_updates u ON u.employment_id=e.employment_id
        WHERE e.trainee_id=? AND e.deleted_at IS NULL AND e.employment_id IN (%s)
        ORDER BY u.effective_date DESC,u.employment_update_id DESC
        """.formatted(placeholders), rs -> {
      Map<Long, Details> result = new HashMap<>();
      while (rs.next()) {
        long id = rs.getLong(1);
        var details = result.get(id);
        if (details == null) {
          details = new Details(rs.getString(2), new ArrayList<>());
          result.put(id, details);
        }
        var update = rs.getObject(3, Long.class);
        if (update != null) {
          details.updates().add(new EmploymentChangeEntry(update, EmploymentChangeType.valueOf(rs.getString(4)),
              rs.getObject(5, LocalDate.class), rs.getString(6), rs.getString(7), rs.getString(8)));
        }
      }
      return result;
    }, args.toArray());
  }

  private String location(Long state, Long district) {
    return jdbc.queryForObject("""
        SELECT NULLIF(CONCAT_WS(', ',
          (SELECT district_name FROM districts WHERE district_id=?),
          (SELECT state_name FROM states WHERE state_id=?)), '')
        """, String.class, district, state);
  }

  private static String clean(String value) {
    return value == null || value.isBlank() ? null : value.strip();
  }

  public record Details(String workLocation, List<EmploymentChangeEntry> updates) {}
  public record EmploymentChangeEntry(long id, EmploymentChangeType type, LocalDate effectiveDate, String previousValue,
                                      String newValue, String message) {}
}
