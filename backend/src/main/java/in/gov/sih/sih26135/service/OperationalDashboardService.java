package in.gov.sih.sih26135.service;

import in.gov.sih.sih26135.dto.request.OperationalDashboardFilter;
import in.gov.sih.sih26135.dto.response.OperationsMisReport;
import in.gov.sih.sih26135.dto.response.OperationsMisReport.IncidentDay;
import in.gov.sih.sih26135.dto.response.OperationalDataQualityScorecardResponse;
import in.gov.sih.sih26135.dto.response.OperationalImportMetricsResponse;
import in.gov.sih.sih26135.dto.response.OperationalSystemHealthResponse;
import java.util.List;

/**
 * Read-only operational dashboard service aggregating data quality scorecards,
 * bulk ingestion metrics, and system health / audit mutation telemetry under strict
 * caller tenancy and RBAC guardrails.
 */
public interface OperationalDashboardService {

  OperationalDataQualityScorecardResponse getDataQualityScorecard(OperationalDashboardFilter filter);

  OperationalImportMetricsResponse getImportMetrics(OperationalDashboardFilter filter);

  OperationalSystemHealthResponse getSystemHealth(OperationalDashboardFilter filter);

  OperationsMisReport getMisOperations(Long stateId, Long districtId, int days);

  List<IncidentDay> getMisIncidentTrend(int days);
}
