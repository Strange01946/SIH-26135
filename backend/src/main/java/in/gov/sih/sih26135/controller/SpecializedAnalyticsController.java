package in.gov.sih.sih26135.controller;

import in.gov.sih.sih26135.dto.request.AnalyticsFilterCriteria;
import in.gov.sih.sih26135.dto.response.OperationsMisReport;
import in.gov.sih.sih26135.dto.response.OperationsMisReport.IncidentDay;
import in.gov.sih.sih26135.response.ApiResponse;
import in.gov.sih.sih26135.security.WorkflowSecurityScopeValidator;
import in.gov.sih.sih26135.service.OperationalDashboardService;
import in.gov.sih.sih26135.service.SpecializedAnalyticsService;
import in.gov.sih.sih26135.service.SpecializedAnalyticsService.CohortReport;
import in.gov.sih.sih26135.service.SpecializedAnalyticsService.DropoutSignal;
import in.gov.sih.sih26135.service.SpecializedAnalyticsService.ExitAreas;
import in.gov.sih.sih26135.service.SpecializedAnalyticsService.WageDistributions;
import in.gov.sih.sih26135.service.SpecializedOutcomesService;
import in.gov.sih.sih26135.service.SpecializedOutcomesService.SpecializedOutcomes;
import in.gov.sih.sih26135.service.SpecializedOutreachService;
import in.gov.sih.sih26135.service.SpecializedOutreachService.SpecializedOutreach;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Positive;
import java.util.List;
import org.springdoc.core.annotations.ParameterObject;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/dashboards/specialized")
@PreAuthorize("hasAuthority('analytics.read')")
@SecurityRequirement(name = "bearerAuth")
public class SpecializedAnalyticsController {
  private final SpecializedAnalyticsService analytics;
  private final SpecializedOutcomesService outcomes;
  private final SpecializedOutreachService outreach;
  private final OperationalDashboardService operations;
  private final WorkflowSecurityScopeValidator scope;

  public SpecializedAnalyticsController(SpecializedAnalyticsService analytics, SpecializedOutcomesService outcomes,
      SpecializedOutreachService outreach, OperationalDashboardService operations, WorkflowSecurityScopeValidator scope) {
    this.analytics = analytics;
    this.outcomes = outcomes;
    this.outreach = outreach;
    this.operations = operations;
    this.scope = scope;
  }

  @GetMapping("/outreach")
  @PreAuthorize(WorkflowSecurityScopeValidator.GOVERNMENT_MIS_READ)
  public ApiResponse<SpecializedOutreach> getSpecializedOutreach(@ParameterObject AnalyticsFilterCriteria criteria) {
    scope.applyGovernmentMisScope(criteria);
    return ApiResponse.ok(outreach.report(criteria));
  }

  @GetMapping("/outcomes")
  @PreAuthorize(WorkflowSecurityScopeValidator.GOVERNMENT_MIS_READ)
  public ApiResponse<SpecializedOutcomes> getSpecializedOutcomes(@ParameterObject AnalyticsFilterCriteria criteria) {
    scope.applyGovernmentMisScope(criteria);
    return ApiResponse.ok(outcomes.report(criteria));
  }

  @GetMapping("/cohorts")
  @PreAuthorize(WorkflowSecurityScopeValidator.GOVERNMENT_MIS_READ)
  public ApiResponse<CohortReport> getSpecializedCohorts(@ParameterObject AnalyticsFilterCriteria criteria) {
    scope.applyGovernmentMisScope(criteria);
    return ApiResponse.ok(analytics.cohortReport(criteria));
  }

  @GetMapping("/wage-distributions")
  @PreAuthorize(WorkflowSecurityScopeValidator.GOVERNMENT_MIS_READ)
  public ApiResponse<WageDistributions> getSpecializedWages(@ParameterObject AnalyticsFilterCriteria criteria) {
    scope.applyGovernmentMisScope(criteria);
    return ApiResponse.ok(analytics.wages(criteria));
  }

  @GetMapping("/exit-areas")
  @PreAuthorize(WorkflowSecurityScopeValidator.GOVERNMENT_MIS_READ)
  public ApiResponse<ExitAreas> getSpecializedExitAreas(@ParameterObject AnalyticsFilterCriteria criteria) {
    scope.applyGovernmentMisScope(criteria);
    return ApiResponse.ok(analytics.exitAreas(criteria));
  }

  @GetMapping("/dropout-signals")
  @PreAuthorize(WorkflowSecurityScopeValidator.GOVERNMENT_MIS_READ)
  public ApiResponse<List<DropoutSignal>> getSpecializedDropoutSignals(@ParameterObject AnalyticsFilterCriteria criteria) {
    scope.applyGovernmentMisScope(criteria);
    return ApiResponse.ok(analytics.dropoutSignals(criteria));
  }

  @GetMapping("/operations")
  @PreAuthorize(WorkflowSecurityScopeValidator.GOVERNMENT_MIS_READ)
  public ApiResponse<OperationsMisReport> getMisOperations(
      @RequestParam(required = false) @Positive Long stateId,
      @RequestParam(required = false) @Positive Long districtId,
      @RequestParam(defaultValue = "30") @Min(7) @Max(90) int days) {
    return ApiResponse.ok(operations.getMisOperations(stateId, districtId, days));
  }

  @GetMapping("/incident-trend")
  @PreAuthorize(WorkflowSecurityScopeValidator.GOVERNMENT_MIS_READ)
  public ApiResponse<List<IncidentDay>> getSpecializedIncidentTrend(@RequestParam(defaultValue = "30") @Min(7) @Max(90) int days) {
    return ApiResponse.ok(operations.getMisIncidentTrend(days));
  }

}
