package in.gov.sih.sih26135.dto.response;

import java.time.LocalDate;
import java.util.List;

public record OperationsMisReport(
    OperationalDataQualityScorecardResponse scorecard,
    OperationalSystemHealthResponse health,
    List<IncidentDay> incidents
) {
  public record IncidentDay(LocalDate day, long errors, long critical) {}
}
