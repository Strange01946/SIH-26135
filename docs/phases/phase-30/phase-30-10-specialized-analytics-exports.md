# Phase 30.10 specialized analytics and MIS exports

Open **Government MIS → Specialized analytics & exports** at `/analytics/specialized`. This matrix follows the numbered queries in `database/phase-18-dashboard-analytical-queries.sql`. The example endpoint names in the frontend brief differ from the implemented Phase 27 contract.

Q12–Q22 use the Government MIS read permission and enforce account jurisdiction. National roles can report nationwide, state administrators are bound to their state, and district officers are bound to their district. The dashboard and exports report exact aggregate counts within that boundary. Location and gender filter trainee records. Financial year, scheme and sector select a training enrollment cohort.

| Query | GET endpoint under `/api/v1/dashboards` | UI and units | Filters | Suppression behavior | Verification |
| --- | --- | --- | --- | --- | --- |
| Q12 | `/specialized/outcomes` → `retention`, `followups` | Distinct eligible and retained trainees at 3, 6 and 12 months from job joining. Counts of automatic and staff-assigned surveys are listed alongside retention. | Reporting cohort | Exact counts. A zero eligible denominator displays no rate. | `specialized-outcomes.spec.mjs` |
| Q13 | `/specialized/outcomes` → `skillGaps` | Current desired-job gaps using the same job requirements and skill evidence as the trainee portal. Counts distinguish unrecorded levels from levels below the requirement. | Reporting cohort, keyword search, sort | Exact counts | `specialized-outcomes.spec.mjs`, `career-skills.spec.mjs` |
| Q14 | `/specialized/outcomes` → `trainingChoices` | Trainee and batch counts for expressed interest, dismissal, and interest with a matching enrollment | Reporting cohort | Exact counts | `specialized-outcomes.spec.mjs` |
| Q15 | `/specialized/outcomes` → `unemployment` | Current unemployed trainee count from current career status. Recorded periods supply duration and re-employment measures. | Reporting cohort | Exact counts. Missing period observations have no rate or average. | `specialized-outcomes.spec.mjs` |
| Q16 | `/specialized/outcomes` → `unemploymentReasons` | Recorded reason, periods, distinct trainees, and duration in days | Reporting cohort, reason search, sort | Exact counts | `specialized-outcomes.spec.mjs` |
| Q17 | `/specialized/outcomes` → `exitReasons` | Employment exits by reason and separation nature, including a self-reported last working day with its reason left unreported | Reporting cohort, reason search, sort | Exact counts | `specialized-outcomes.spec.mjs` |
| Q18 | `/specialized/outcomes` → `separations` | Voluntary, involuntary, and other or unclassified exit counts | Reporting cohort | Exact counts | `specialized-outcomes.spec.mjs` |
| Q19 | `/specialized/outreach` → `followups` | Scheduled, due, upcoming, completed, unavailable and cancelled employment follow-up assignments by automatic or staff-assigned source. Due and upcoming use current consent and opening dates. | Reporting cohort | Exact counts | `specialized-outreach.spec.mjs`, `specialized-outcomes.spec.mjs` |
| Q20 | `/specialized/outreach` → `surveys` | Assigned surveys, open and due assignments, assignments with a submission, and direct submissions by survey purpose | Reporting cohort, purpose search and sort | Exact counts | `specialized-outreach.spec.mjs` |
| Q21 | `/specialized/outreach` → `requests`, `directJobs` | Actual verification requests across all cycles. Counts include open, overdue, verified, rejected, other outcomes, and closed without an outcome. Jobs recorded by trainees and confirmed by employers outside the request workflow are counted separately. | Reporting cohort | Exact counts | `specialized-outreach.spec.mjs` |
| Q22 | `/specialized/outreach` → `methods` | Latest recorded verification outcomes per job, grouped by method and outcome, with counts of outcomes backed by evidence | Reporting cohort, method search and sort | Exact counts | `specialized-outreach.spec.mjs` |

## Additional views

| View | Real GET endpoint | Filters and release |
| --- | --- | --- |
| Current pay brackets, matched pay curves and pay change | `/api/v1/dashboards/specialized/cohorts` → `wages` | Exact counts in the assigned jurisdiction. Dated monthly and annual-equivalent INR wages from self-reported and employer-confirmed jobs. One current observation per trainee. Paired medians and distributions use the last recorded pay before enrollment and the latest pay from a primary-linked post-training job, once per trainee. |
| Attendance and assessment warnings | `/api/v1/dashboards/specialized/cohorts` → `signals` | Exact distinct counts by provider and trainee district. Attendance uses marked, finished booked sessions in consecutive 14-day windows during active training. Assessment lag counts published assessments awaiting scheduling seven days after the last session or incomplete seven days after the scheduled start. Completed assessments leave the warning queue. |
| Attrition by sector and district | `/api/v1/dashboards/specialized/cohorts` → `exits` | Exact counts for jobs with a recorded exit or last working day. Sector follows the primary training and district follows the trainee’s location. Unlinked jobs appear under an unknown sector without training filters. |
| Data cleanliness and issue activity | `/api/v1/dashboards/specialized/operations` → `scorecard` | Exact operational scorecard within the authorized geography. The index uses distinct affected records and all current unresolved issues. The period filters the issue-activity metrics. Jobs with missing work geography use the trainee’s location where it applies. |
| Incident trends and activity summary | `/api/v1/dashboards/specialized/operations` → `health`, `incidents` | Same authorized geography and the same 7-, 30-, or 90-day window. The trend and summary count the same recorded errors and critical events. Live infrastructure diagnostics retain the existing Actuator permissions. |

## Exports

`/api/v1/analytics/export/specialized-outreach/{csv|json}` exports the same aggregate report, filters and jurisdiction as the Outreach and verification tab.

`/api/v1/analytics/export/specialized-cohorts/{csv|json}` exports the same wage distributions, matched medians, warnings and regional exits as the Wages and early warnings tab. `specialized-cohorts.spec.mjs` verifies the live dashboard, geography boundaries and both formats.

`/api/v1/analytics/export/specialized-operations/{csv|json}` uses the Operations tab’s geographic scope and reporting period. `specialized-operations.spec.mjs` checks the current cleanliness score, windowed issue and incident counts, scope, and downloads.

The export dialog supports CSV and JSON. `/api/v1/analytics/export/specialized-outcomes/{csv|json}` uses the same aggregate report, filters and jurisdiction as the Retention, skills and attrition tab. DSDP requires district scope, QPR requires nationwide scope, and the provider scorecard uses the existing provider/state scope rules. The candidate report offers selectable columns from `/api/v1/analytics/export/candidates/columns` and streams from `/api/v1/analytics/export/candidates/{csv|json}`.

The candidate report requires `analytics.read`, `trainee.read`, verified nationwide scope, and each candidate’s latest active `ANALYTICS` consent. It projects one row from the latest enrollment per candidate and accepts filters that preserve the complete privacy grouping. The grouping includes financial year, scheme, sector, state, district, gender, and recorded outcome stage regardless of the selected projection. Groups below k=5 are excluded before writing. Rows carry no identifiers or individual wage values. The existing export quotas and maximum row ceiling are applied.

The browser sends the bearer token in the request header. It pipes response chunks to a user-selected file when the save picker is available, or writes to the origin-private filesystem and offers the staged file to browser downloads. A changed or compressed/unknown length uses bytes received, with a percentage indicator only for a reliable uncompressed total. [File System API](https://developer.mozilla.org/en-US/docs/Web/API/File_System_API) · [MySQL Connector/J streaming](https://dev.mysql.com/doc/connector-j/en/connector-j-reference-implementation-notes.html).

The live Chromium run used Spring Boot, Vite, and the isolated `SIH26135_TEST` database. It verified all eleven formal panels, recorded wage and dropout data, the DQI gauge against the actual scorecard API, and all three statutory attachment routes. The disk-backed browser download produced 10,003 rows in each candidate file. The CSV was 190,031 bytes and the JSON was 470,342 bytes. Both contained the selected two columns. Three candidates in a sparse group, a candidate with revoked consent, and a candidate without consent were excluded. The temporary data and files were removed.

`frontend/src/__tests__/analytics/misExport.test.ts` covers column parameters, measured and unmeasured byte progress, and aborting on a truncated response. The backend regression breadth includes `AnalyticsExportTest`, `AnalyticsStatisticalDisclosureControlTest`, `RetentionAttritionDashboardIntegrationTest`, `SkillGapDashboardIntegrationTest`, `DataIntegrityDashboardIntegrationTest`, and `OperationalDashboardIntegrationTest`.
