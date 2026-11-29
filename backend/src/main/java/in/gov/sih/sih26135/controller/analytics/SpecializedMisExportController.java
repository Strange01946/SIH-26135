package in.gov.sih.sih26135.controller.analytics;

import in.gov.sih.sih26135.dto.request.AnalyticsFilterCriteria;
import in.gov.sih.sih26135.dto.response.OperationsMisReport;
import in.gov.sih.sih26135.security.WorkflowSecurityScopeValidator;
import in.gov.sih.sih26135.service.OperationalDashboardService;
import in.gov.sih.sih26135.service.SpecializedAnalyticsService;
import in.gov.sih.sih26135.service.SpecializedAnalyticsService.Bucket;
import in.gov.sih.sih26135.service.SpecializedAnalyticsService.CohortReport;
import in.gov.sih.sih26135.service.SpecializedOutcomesService;
import in.gov.sih.sih26135.service.SpecializedOutcomesService.SpecializedOutcomes;
import in.gov.sih.sih26135.service.SpecializedOutreachService;
import in.gov.sih.sih26135.service.SpecializedOutreachService.SpecializedOutreach;
import in.gov.sih.sih26135.service.export.SafeCsvStreamWriter;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.constraints.Positive;
import java.io.IOException;
import java.util.Arrays;
import java.util.List;
import org.springdoc.core.annotations.ParameterObject;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.mvc.method.annotation.StreamingResponseBody;

@RestController
@RequestMapping("/api/v1/analytics/export")
@PreAuthorize(WorkflowSecurityScopeValidator.GOVERNMENT_MIS_READ)
@SecurityRequirement(name = "bearerAuth")
public class SpecializedMisExportController {
  private static final MediaType CSV_MEDIA_TYPE = MediaType.parseMediaType("text/csv; charset=UTF-8");
  private static final List<String> CSV_HEADER = List.of("Query", "Group", "Detail", "Metric", "Value");
  private final SpecializedOutcomesService outcomes;
  private final SpecializedOutreachService outreach;
  private final SpecializedAnalyticsService analytics;
  private final OperationalDashboardService operations;
  private final WorkflowSecurityScopeValidator scope;

  public SpecializedMisExportController(SpecializedOutcomesService outcomes, SpecializedOutreachService outreach,
      SpecializedAnalyticsService analytics, OperationalDashboardService operations, WorkflowSecurityScopeValidator scope) {
    this.outcomes = outcomes;
    this.outreach = outreach;
    this.analytics = analytics;
    this.operations = operations;
    this.scope = scope;
  }

  @GetMapping(value = "/specialized-outcomes/json", produces = MediaType.APPLICATION_JSON_VALUE)
  public ResponseEntity<SpecializedOutcomes> exportSpecializedOutcomesJson(@ParameterObject AnalyticsFilterCriteria criteria) {
    scope.applyGovernmentMisScope(criteria);
    return download("specialized-outcomes.json").body(outcomes.report(criteria));
  }

  @GetMapping(value = "/specialized-outcomes/csv", produces = "text/csv")
  public ResponseEntity<StreamingResponseBody> exportSpecializedOutcomesCsv(@ParameterObject AnalyticsFilterCriteria criteria) {
    scope.applyGovernmentMisScope(criteria);
    SpecializedOutcomes report = outcomes.report(criteria);
    return download("specialized-outcomes.csv").contentType(CSV_MEDIA_TYPE).body(output -> {
      try (var csv = new SafeCsvStreamWriter(output)) {
        csv.writeHeader(CSV_HEADER);
        writeReport(csv, report);
      }
    });
  }

  @GetMapping(value = "/specialized-outreach/json", produces = MediaType.APPLICATION_JSON_VALUE)
  public ResponseEntity<SpecializedOutreach> exportSpecializedOutreachJson(@ParameterObject AnalyticsFilterCriteria criteria) {
    scope.applyGovernmentMisScope(criteria);
    return download("specialized-outreach.json").body(outreach.report(criteria));
  }

  @GetMapping(value = "/specialized-outreach/csv", produces = "text/csv")
  public ResponseEntity<StreamingResponseBody> exportSpecializedOutreachCsv(@ParameterObject AnalyticsFilterCriteria criteria) {
    scope.applyGovernmentMisScope(criteria);
    SpecializedOutreach report = outreach.report(criteria);
    return download("specialized-outreach.csv").contentType(CSV_MEDIA_TYPE).body(output -> {
      try (var csv = new SafeCsvStreamWriter(output)) {
        csv.writeHeader(CSV_HEADER);
        writeReport(csv, report);
      }
    });
  }

  @GetMapping(value = "/specialized-cohorts/json", produces = MediaType.APPLICATION_JSON_VALUE)
  public ResponseEntity<CohortReport> exportSpecializedCohortsJson(@ParameterObject AnalyticsFilterCriteria criteria) {
    scope.applyGovernmentMisScope(criteria);
    return download("specialized-cohorts.json").body(analytics.cohortReport(criteria));
  }

  @GetMapping(value = "/specialized-cohorts/csv", produces = "text/csv")
  @ApiResponse(responseCode = "200", description = "OK",
      content = @Content(mediaType = "text/csv", schema = @Schema(type = "string", format = "binary")))
  public void exportSpecializedCohortsCsv(@ParameterObject AnalyticsFilterCriteria criteria, HttpServletResponse response)
      throws IOException {
    scope.applyGovernmentMisScope(criteria);
    CohortReport report = analytics.cohortReport(criteria);
    try (var csv = csvDownload(response, "specialized-cohorts.csv")) {
      csv.writeHeader(CSV_HEADER);
      writeReport(csv, report);
    }
  }

  @GetMapping(value = "/specialized-operations/json", produces = MediaType.APPLICATION_JSON_VALUE)
  public ResponseEntity<OperationsMisReport> exportOperationsJson(
      @RequestParam(required = false) @Positive Long stateId, @RequestParam(required = false) @Positive Long districtId,
      @RequestParam(defaultValue = "30") int days) {
    return download("specialized-operations.json").body(operations.getMisOperations(stateId, districtId, days));
  }

  @GetMapping(value = "/specialized-operations/csv", produces = "text/csv")
  @ApiResponse(responseCode = "200", description = "OK",
      content = @Content(mediaType = "text/csv", schema = @Schema(type = "string", format = "binary")))
  public void exportOperationsCsv(
      @RequestParam(required = false) @Positive Long stateId, @RequestParam(required = false) @Positive Long districtId,
      @RequestParam(defaultValue = "30") int days, HttpServletResponse response) throws IOException {
    var report = operations.getMisOperations(stateId, districtId, days);
    try (var csv = csvDownload(response, "specialized-operations.csv")) {
      csv.writeHeader(CSV_HEADER);
      writeReport(csv, report);
    }
  }

  private static SafeCsvStreamWriter csvDownload(HttpServletResponse response, String filename) throws IOException {
    download(filename).contentType(CSV_MEDIA_TYPE).build().getHeaders().forEach(
        (header, values) -> values.forEach(value -> response.setHeader(header, value)));
    return new SafeCsvStreamWriter(response.getOutputStream());
  }

  private static void writeReport(SafeCsvStreamWriter csv, OperationsMisReport report) throws IOException {
    var score = report.scorecard();
    write(csv, "Data quality", "Current record cohort", "", "Cleanliness index percent", score.dataCleanlinessIndexPct());
    write(csv, "Data quality", "Current record cohort", "", "Eligible records", score.eligiblePopulation());
    write(csv, "Data quality", "Current record cohort", "", "Affected records", score.distinctAffectedEntities());
    write(csv, "Data quality", "Current record cohort", "", "Clean records", score.cleanEntitiesEstimate());
    for (var row : score.domainBreakdown()) {
      write(csv, "Data quality", row.entityType(), "", "Eligible records", row.eligibleCount());
      write(csv, "Data quality", row.entityType(), "", "Affected records", row.distinctAffectedCount());
      write(csv, "Data quality", row.entityType(), "", "Unresolved issues", row.activeIssueCount());
      write(csv, "Data quality", row.entityType(), "", "Cleanliness index percent", row.cleanlinessIndexPct());
    }
    write(csv, "Data quality", "Issue activity", "", "Open issues detected in period", score.totalActiveIssues());
    write(csv, "Data quality", "Issue activity", "", "Resolved issues", score.resolvedIssueCount());
    write(csv, "Data quality", "Issue activity", "", "Reopened issues", score.reopenedIssueCount());
    write(csv, "Data quality", "Issue activity", "", "Mean resolution time hours", score.averageResolutionTimeHours());
    for (var row : score.topFailingRules()) {
      write(csv, "Data quality", "Rules with open issues", row.ruleName(), "Open issues", row.activeIssueCount());
      write(csv, "Data quality", "Rules with open issues", row.ruleName(), "Affected records", row.distinctAffectedEntities());
    }
    var health = report.health();
    write(csv, "Operations", "Period", "", "Start", health.windowStart());
    write(csv, "Operations", "Period", "", "End exclusive", health.windowEndExclusive());
    write(csv, "Operations", "System events", "", "Total recorded events", health.totalIncidents());
    for (var severity : health.incidentsBySeverity().entrySet()) {
      write(csv, "Operations", "System events", severity.getKey(), "Events", severity.getValue());
    }
    write(csv, "Operations", "Audit", "", "Recorded mutations", health.auditMutationVolume());
    for (var day : report.incidents()) {
      write(csv, "Operations", "Daily incidents", day.day().toString(), "Errors", day.errors());
      write(csv, "Operations", "Daily incidents", day.day().toString(), "Critical events", day.critical());
    }
  }

  private static void writeReport(SafeCsvStreamWriter csv, CohortReport report) throws IOException {
    var wages = report.wages();
    writeBrackets(csv, "Current monthly wages", wages.currentWages());
    writeBrackets(csv, "Before training", wages.beforeTraining());
    writeBrackets(csv, "After training", wages.afterTraining());
    writeBrackets(csv, "Monthly pay change", wages.pairedChange());
    var paired = wages.pairedWages();
    write(csv, "Wages", "Comparable pay records", "", "Trainees", paired.trainees());
    write(csv, "Wages", "Comparable pay records", "", "Median before pay INR per month", paired.medianBeforePay());
    write(csv, "Wages", "Comparable pay records", "", "Median latest pay INR per month", paired.medianAfterPay());
    write(csv, "Wages", "Comparable pay records", "", "Median wage growth percent", paired.medianChangePct());
    for (var row : report.signals()) {
      write(csv, "Early warnings", row.district(), row.provider(), "Trainees monitored", row.candidatesMonitored());
      write(csv, "Early warnings", row.district(), row.provider(), "Attendance dip", row.attendanceDips());
      write(csv, "Early warnings", row.district(), row.provider(), "Assessment lag", row.assessmentLags());
      write(csv, "Early warnings", row.district(), row.provider(), "Trainees with a warning", row.candidatesWithSignal());
    }
    for (var row : report.exits().sectors()) write(csv, "Regional exits", "Sector", row.name(), "Recorded exits", row.exits());
    for (var row : report.exits().districts()) write(csv, "Regional exits", "District", row.name(), "Recorded exits", row.exits());
  }

  private static void writeBrackets(SafeCsvStreamWriter csv, String group, List<Bucket> rows) throws IOException {
    for (var row : rows) write(csv, "Wages", group, row.label(), "Trainees", row.count());
  }

  private static ResponseEntity.BodyBuilder download(String filename) {
    return ResponseEntity.ok().cacheControl(CacheControl.noStore())
        .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=\"" + filename + "\"")
        .header("X-Content-Type-Options", "nosniff");
  }

  private static void writeReport(SafeCsvStreamWriter csv, SpecializedOutcomes report) throws IOException {
    for (var row : report.retention()) {
      String months = row.months() + " months";
      write(csv, "Q12", months, "", "Eligible trainees", row.eligibleTrainees());
      write(csv, "Q12", months, "", "Retained trainees", row.retainedTrainees());
      write(csv, "Q12", months, "", "Retention rate percent", row.ratePct());
    }
    for (var row : report.followups()) {
      write(csv, "Q12", "Employment follow-ups", row.source(), "Scheduled", row.scheduled());
      write(csv, "Q12", "Employment follow-ups", row.source(), "Open and due", row.due());
      write(csv, "Q12", "Employment follow-ups", row.source(), "Completed", row.completed());
    }
    for (var row : report.skillGaps()) {
      write(csv, "Q13", row.skill(), "", "Trainees with a gap", row.trainees());
      write(csv, "Q13", row.skill(), "", "Level unrecorded", row.missingLevels());
      write(csv, "Q13", row.skill(), "", "Below required level", row.belowRequiredLevels());
    }
    for (var row : report.vacancySkillDemand()) {
      String location = String.join(" · ", row.role(), row.sector(), row.state(), row.district());
      write(csv, "Employer skill demand", row.skill(), location, "Open job postings", row.postings());
      write(csv, "Employer skill demand", row.skill(), location, "Advertised openings", row.openings());
      write(csv, "Employer skill demand", row.skill(), location, "Upcoming local training batches", row.upcomingBatches());
    }
    var choices = report.trainingChoices();
    write(csv, "Q14", "Training suggestions", "", "Marked interested", choices.interested());
    write(csv, "Q14", "Training suggestions", "", "Dismissed", choices.dismissed());
    write(csv, "Q14", "Training suggestions", "", "Interested and enrolled", choices.interestedAndEnrolled());
    var unemployment = report.unemployment();
    write(csv, "Q15", "Unemployment", "", "Currently recorded as unemployed", unemployment.currentTrainees());
    write(csv, "Q15", "Unemployment", "", "Recorded periods", unemployment.periods());
    write(csv, "Q15", "Unemployment", "", "Periods with re-employment", unemployment.reemployedPeriods());
    write(csv, "Q15", "Unemployment", "", "Mean period duration days", unemployment.averageDays());
    write(csv, "Q15", "Unemployment", "", "Re-employment rate percent", unemployment.reemploymentRatePct());
    for (var row : report.unemploymentReasons()) {
      write(csv, "Q16", row.reason(), "", "Periods", row.periods());
      write(csv, "Q16", row.reason(), "", "Trainees", row.trainees());
      write(csv, "Q16", row.reason(), "", "Mean period duration days", row.averageDays());
    }
    for (var row : report.exitReasons()) {
      write(csv, "Q17", row.reason(), row.nature(), "Exit events", row.events());
      write(csv, "Q17", row.reason(), row.nature(), "Trainees", row.trainees());
    }
    var separations = report.separations();
    write(csv, "Q18", "Separations", "", "Voluntary exits", separations.voluntary());
    write(csv, "Q18", "Separations", "", "Involuntary exits", separations.involuntary());
    write(csv, "Q18", "Separations", "", "Other or unclassified exits", separations.other());
  }

  private static void writeReport(SafeCsvStreamWriter csv, SpecializedOutreach report) throws IOException {
    for (var row : report.followups()) {
      write(csv, "Q19", row.source(), "", "Scheduled", row.scheduled());
      write(csv, "Q19", row.source(), "", "Open and due", row.due());
      write(csv, "Q19", row.source(), "", "Upcoming", row.upcoming());
      write(csv, "Q19", row.source(), "", "Completed", row.completed());
      write(csv, "Q19", row.source(), "", "Unavailable", row.unavailable());
      write(csv, "Q19", row.source(), "", "Cancelled", row.cancelled());
    }
    for (var row : report.surveys()) {
      write(csv, "Q20", row.purpose(), "", "Assigned", row.assigned());
      write(csv, "Q20", row.purpose(), "", "Open and due", row.due());
      write(csv, "Q20", row.purpose(), "", "Assigned surveys submitted", row.assignedSubmitted());
      write(csv, "Q20", row.purpose(), "", "Direct submissions", row.directSubmitted());
    }
    var requests = report.requests();
    write(csv, "Q21", "Verification requests", "", "Open", requests.open());
    write(csv, "Q21", "Verification requests", "", "Overdue", requests.overdue());
    write(csv, "Q21", "Verification requests", "", "Verified", requests.verified());
    write(csv, "Q21", "Verification requests", "", "Rejected or disputed", requests.rejected());
    write(csv, "Q21", "Verification requests", "", "Other outcomes", requests.otherOutcomes());
    write(csv, "Q21", "Verification requests", "", "Closed without outcome", requests.closedWithoutOutcome());
    write(csv, "Q21", "Jobs without a verification request", "", "Trainee-reported", report.directJobs().traineeReported());
    write(csv, "Q21", "Jobs without a verification request", "", "Employer-confirmed", report.directJobs().employerConfirmed());
    for (var row : report.methods()) {
      write(csv, "Q22", row.method(), "", "Recorded", row.recorded());
      write(csv, "Q22", row.method(), "", "Verified", row.verified());
      write(csv, "Q22", row.method(), "", "Rejected", row.rejected());
      write(csv, "Q22", row.method(), "", "Other outcomes", row.other());
      write(csv, "Q22", row.method(), "", "With evidence", row.withEvidence());
    }
  }

  private static void write(SafeCsvStreamWriter csv, String query, String group, String detail, String metric, Object value)
      throws IOException {
    csv.writeRow(Arrays.asList(query, group, detail, metric, value));
  }
}
