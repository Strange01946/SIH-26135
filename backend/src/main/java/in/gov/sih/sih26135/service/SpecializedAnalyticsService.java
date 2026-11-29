package in.gov.sih.sih26135.service;

import static in.gov.sih.sih26135.service.MisEmploymentOutcomes.JOB_HISTORY;

import in.gov.sih.sih26135.dto.request.AnalyticsFilterCriteria;
import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@Transactional(readOnly = true)
public class SpecializedAnalyticsService {
  public record Bucket(String label, long count) {}
  public record PairedWages(long trainees, BigDecimal medianBeforePay, BigDecimal medianAfterPay,
                            BigDecimal medianChangePct) {}
  public record WageDistributions(List<Bucket> currentWages, List<Bucket> beforeTraining,
                                  List<Bucket> afterTraining, List<Bucket> pairedChange, PairedWages pairedWages) {}
  public record ExitArea(String key, String name, long exits) {}
  public record ExitAreas(List<ExitArea> sectors, List<ExitArea> districts) {}
  public record DropoutSignal(String key, String district, String provider, long attendanceDips,
                              long assessmentLags, long candidatesWithSignal, long candidatesMonitored) {}
  public record CohortReport(WageDistributions wages, ExitAreas exits, List<DropoutSignal> signals) {}

  private record WageCount(String series, int bracket, long count, BigDecimal beforePay,
                           BigDecimal afterPay, BigDecimal changePct) {}
  private static final List<String> SALARY_LABELS = List.of("Under ₹10,000", "₹10,000–<₹15,000",
      "₹15,000–<₹25,000", "₹25,000 and above");
  private static final List<String> CHANGE_LABELS = List.of("Decline", "No change", "Increase <₹5,000",
      "Increase ₹5,000–<₹10,000", "Increase ₹10,000 and above");
  private static final String MATCH_PRIMARY_TRAINING = """
      (?=0 OR EXISTS(SELECT 1 FROM selected_training t WHERE t.enrollment_id=j.enrollment_id AND t.trainee_id=j.trainee_id))
      """;
  private final JdbcTemplate jdbc;

  public SpecializedAnalyticsService(JdbcTemplate jdbc) {
    this.jdbc = jdbc;
  }

  public CohortReport cohortReport(AnalyticsFilterCriteria criteria) {
    return new CohortReport(wages(criteria), exitAreas(criteria), dropoutSignals(criteria));
  }

  public WageDistributions wages(AnalyticsFilterCriteria criteria) {
    var cohort = MisReportingCohort.from(criteria);
    var counts = jdbc.query(cohort.sql() + JOB_HISTORY + """
        , wage_jobs AS (
          SELECT * FROM jobs WHERE is_wage_employment=1
        ), salary_entries AS (
          SELECT j.employment_id,sh.salary_amount,sh.salary_frequency_id,sh.currency_code,sh.effective_from,sh.effective_to
          FROM wage_jobs j JOIN salary_history sh ON sh.employment_id=j.employment_id AND sh.trainee_id=j.trainee_id
          JOIN ref_record_verification_status vs ON vs.record_verification_status_id=sh.record_verification_status_id
          WHERE sh.effective_from BETWEEN j.start_date AND LEAST(COALESCE(j.ends_on,CURRENT_DATE),CURRENT_DATE)
            AND vs.status_code<>'REJECTED'
          UNION ALL
          SELECT j.employment_id,j.starting_salary,j.salary_frequency_id,j.currency_code,j.start_date,NULL
          FROM wage_jobs j WHERE j.starting_salary IS NOT NULL AND NOT EXISTS (
            SELECT 1 FROM salary_history sh WHERE sh.employment_id=j.employment_id AND sh.effective_from=j.start_date
          )
        ), monthly_pay AS (
          SELECT j.trainee_id,j.enrollment_id,j.start_date,ob.employment_id,ob.effective_from,ob.effective_to,
            CASE WHEN ob.currency_code='INR' AND sf.frequency_code='MONTHLY' THEN ob.salary_amount
                 WHEN ob.currency_code='INR' AND sf.frequency_code='ANNUAL' THEN ob.salary_amount/12 END AS amount
          FROM salary_entries ob JOIN wage_jobs j USING (employment_id)
          JOIN ref_salary_frequency sf ON sf.salary_frequency_id=ob.salary_frequency_id
        ), current_candidates AS (
          SELECT p.amount,p.effective_to,
                 ROW_NUMBER() OVER (PARTITION BY p.trainee_id ORDER BY p.effective_from DESC,p.employment_id DESC) rn
          FROM monthly_pay p JOIN wage_jobs j USING (employment_id)
          WHERE j.is_current=1 AND j.is_active_flag=1 AND (j.ends_on IS NULL OR j.ends_on>=CURRENT_DATE)
            AND
        """ + MATCH_PRIMARY_TRAINING + """
        ), observations AS (
          SELECT t.enrollment_id,t.trainee_id,t.completed_on,
            (SELECT p.amount FROM monthly_pay p
             WHERE p.trainee_id=t.trainee_id AND p.effective_from<t.enrollment_date
             ORDER BY p.effective_from DESC,p.employment_id DESC LIMIT 1) AS before_pay,
            (SELECT p.amount FROM monthly_pay p
             WHERE p.trainee_id=t.trainee_id AND p.enrollment_id=t.enrollment_id AND p.start_date>=t.completed_on
             ORDER BY p.effective_from DESC,p.employment_id DESC LIMIT 1) AS after_pay
          FROM selected_training t WHERE t.completed_on<=CURRENT_DATE
        ), paired AS (
          SELECT trainee_id,before_pay,after_pay,(after_pay-before_pay)*100/before_pay AS growth_pct,
            ROW_NUMBER() OVER (PARTITION BY trainee_id ORDER BY completed_on DESC,enrollment_id DESC) rn
          FROM observations WHERE before_pay>0 AND after_pay IS NOT NULL
        ), ranked AS (
          SELECT before_pay,after_pay,growth_pct,COUNT(*) OVER() AS total,
            ROW_NUMBER() OVER(ORDER BY before_pay,trainee_id) AS before_position,
            ROW_NUMBER() OVER(ORDER BY after_pay,trainee_id) AS after_position,
            ROW_NUMBER() OVER(ORDER BY growth_pct,trainee_id) AS growth_position
          FROM paired WHERE rn=1
        ), ranks AS (
          SELECT *,(total+1) DIV 2 AS lower_middle,(total+2) DIV 2 AS upper_middle FROM ranked
        ), levels AS (
          SELECT 'current' series,amount FROM current_candidates WHERE rn=1
            AND amount IS NOT NULL AND (effective_to IS NULL OR effective_to>=CURRENT_DATE)
          UNION ALL SELECT 'before', before_pay FROM paired WHERE rn = 1
          UNION ALL SELECT 'after', after_pay FROM paired WHERE rn = 1
        )
        SELECT series, CASE WHEN amount < 10000 THEN 0 WHEN amount < 15000 THEN 1
                            WHEN amount < 25000 THEN 2 ELSE 3 END bracket, COUNT(*),NULL,NULL,NULL
        FROM levels GROUP BY series, bracket
        UNION ALL
        SELECT 'change', CASE WHEN after_pay < before_pay THEN 0 WHEN after_pay = before_pay THEN 1
          WHEN after_pay - before_pay < 5000 THEN 2 WHEN after_pay - before_pay < 10000 THEN 3 ELSE 4 END bracket,
          COUNT(*),NULL,NULL,NULL
        FROM paired WHERE rn = 1 GROUP BY bracket
        UNION ALL
        SELECT 'summary',0,COUNT(*),
          ROUND(AVG(IF(before_position IN (lower_middle,upper_middle),before_pay,NULL)),2),
          ROUND(AVG(IF(after_position IN (lower_middle,upper_middle),after_pay,NULL)),2),
          ROUND(AVG(IF(growth_position IN (lower_middle,upper_middle),growth_pct,NULL)),2)
        FROM ranks
        """, (rs, row) -> new WageCount(rs.getString(1), rs.getInt(2), rs.getLong(3),
            rs.getBigDecimal(4), rs.getBigDecimal(5), rs.getBigDecimal(6)), cohort.arguments(cohort.trainingFiltered()));
    var summary = counts.stream().filter(row -> row.series().equals("summary")).findFirst().orElseThrow();
    return new WageDistributions(buckets(counts, "current", SALARY_LABELS), buckets(counts, "before", SALARY_LABELS),
        buckets(counts, "after", SALARY_LABELS), buckets(counts, "change", CHANGE_LABELS),
        new PairedWages(summary.count(), summary.beforePay(), summary.afterPay(), summary.changePct()));
  }

  private List<Bucket> buckets(List<WageCount> counts, String series, List<String> labels) {
    Map<Integer, Long> values = counts.stream().filter(row -> row.series().equals(series))
        .collect(Collectors.toMap(WageCount::bracket, WageCount::count));
    return IntStream.range(0, labels.size())
        .mapToObj(index -> new Bucket(labels.get(index), values.getOrDefault(index, 0L))).toList();
  }

  public ExitAreas exitAreas(AnalyticsFilterCriteria criteria) {
    var cohort = MisReportingCohort.from(criteria);
    var exits = jdbc.query(cohort.sql() + JOB_HISTORY + """
        , exits AS (
          SELECT t.district_id, c.sector_id
          FROM jobs j JOIN trainees t USING (trainee_id)
          LEFT JOIN training_enrollments en ON en.enrollment_id = j.enrollment_id AND en.deleted_at IS NULL
          LEFT JOIN courses c ON c.course_id = en.course_id AND c.deleted_at IS NULL
          WHERE j.ends_on<=CURRENT_DATE AND
        """ + MATCH_PRIMARY_TRAINING + """
        )
        SELECT 'sector' dimension, COALESCE(CAST(s.sector_id AS CHAR), 'unknown') area_key,
               COALESCE(s.sector_name, 'Sector not recorded') label,
               COUNT(*) exit_count
        FROM exits x LEFT JOIN sectors s ON s.sector_id = x.sector_id GROUP BY s.sector_id, s.sector_name
        UNION ALL
        SELECT 'district', COALESCE(CAST(d.district_id AS CHAR), 'unknown'),
               COALESCE(CONCAT(d.district_name, ', ', st.state_name), 'District not recorded'),
               COUNT(*)
        FROM exits x LEFT JOIN districts d USING (district_id)
        LEFT JOIN states st ON st.state_id = d.state_id GROUP BY d.district_id, d.district_name, st.state_name
        """, (rs, row) -> Map.entry(rs.getString(1), new ExitArea(rs.getString(2), rs.getString(3), rs.getLong(4))),
        cohort.arguments(cohort.trainingFiltered()));
    return new ExitAreas(exitAreas(exits, "sector"), exitAreas(exits, "district"));
  }

  private List<ExitArea> exitAreas(List<Map.Entry<String, ExitArea>> exits, String dimension) {
    return exits.stream().filter(row -> row.getKey().equals(dimension)).map(Map.Entry::getValue)
        .sorted(Comparator.comparing(ExitArea::name).thenComparing(ExitArea::key)).toList();
  }

  public List<DropoutSignal> dropoutSignals(AnalyticsFilterCriteria criteria) {
    var cohort = MisReportingCohort.from(criteria);
    var now = LocalDateTime.now(ZoneId.of("Asia/Kolkata"));
    return jdbc.query(cohort.sql() + """
        , clock AS (SELECT CAST(? AS DATETIME) now_ist),
        roster AS (
          SELECT t.*,pub.assessment_id,pub.starts_at AS exam_start,
            (pub.assessment_id IS NULL AND bstat.status_code IN ('OPEN','ONGOING')
              AND t.enrollment_status_code IN ('ENROLLED','IN_PROGRESS')) AS training_active
          FROM selected_training t JOIN training_batches b USING (batch_id)
          JOIN ref_batch_status bstat USING (batch_status_id)
          LEFT JOIN batch_assessment_publications pub USING (batch_id)
          WHERE b.deleted_at IS NULL AND b.start_date<=CURRENT_DATE
            AND bstat.status_code IN ('OPEN','ONGOING','COMPLETED')
            AND t.enrollment_status_code IN ('ENROLLED','IN_PROGRESS','COMPLETED')
            AND (pub.assessment_id IS NULL OR (pub.completed_at IS NULL AND EXISTS (
              SELECT 1 FROM assessments exam JOIN trainee_assessments ta USING (assessment_id)
              WHERE exam.assessment_id=pub.assessment_id AND exam.deleted_at IS NULL AND exam.lifecycle_status_id=1
                AND ta.enrollment_id=t.enrollment_id AND ta.trainee_id=t.trainee_id
            )))
        ), slots AS (
        """ + BatchSessionAttendanceService.SCHEDULE + """
          AND v.batch_id IN (SELECT batch_id FROM roster)
        ), last_sessions AS (
          SELECT batch_id,MAX(ends_at) last_end FROM slots GROUP BY batch_id
        ), attendance AS (
          SELECT a.enrollment_id,
                 SUM(a.session_date>=DATE(c.now_ist)-INTERVAL 13 DAY) recent_count,
                 SUM(a.session_date<DATE(c.now_ist)-INTERVAL 13 DAY) earlier_count,
                 AVG(IF(a.session_date>=DATE(c.now_ist)-INTERVAL 13 DAY,st.counts_as_present,NULL)) recent_rate,
                 AVG(IF(a.session_date<DATE(c.now_ist)-INTERVAL 13 DAY,st.counts_as_present,NULL)) earlier_rate
          FROM roster t JOIN attendance_records a ON a.enrollment_id=t.enrollment_id AND a.trainee_id=t.trainee_id
          JOIN slots s ON s.batch_id=t.batch_id AND a.batch_id=s.batch_id
            AND DATE(s.starts_at)=a.session_date AND s.sequence_number=a.session_sequence
          JOIN ref_attendance_status st USING (attendance_status_id) CROSS JOIN clock c
          WHERE t.training_active AND s.ends_at<=c.now_ist
            AND a.session_date BETWEEN DATE(c.now_ist)-INTERVAL 27 DAY AND DATE(c.now_ist)
            AND a.session_date>=t.enrollment_date
            AND st.status_code IN ('PRESENT','ABSENT','LATE','HALF_DAY')
          GROUP BY a.enrollment_id
        ), signals AS (
          SELECT e.trainee_id, e.provider_id, e.trainee_district_id,
                 IFNULL(a.recent_count >= 3 AND a.earlier_count >= 3 AND a.recent_rate < 0.75
                    AND a.earlier_rate - a.recent_rate >= 0.15, 0) attendance_dip,
                 IFNULL(e.assessment_id IS NOT NULL AND COALESCE(e.exam_start,s.last_end)<=c.now_ist-INTERVAL 7 DAY,0) assessment_lag
          FROM roster e LEFT JOIN attendance a USING (enrollment_id)
          LEFT JOIN last_sessions s USING (batch_id) CROSS JOIN clock c
          WHERE e.training_active OR e.assessment_id IS NOT NULL
        )
        SELECT CONCAT(p.provider_id, '-', COALESCE(d.district_id, 0)) team,
               COALESCE(d.district_name, 'District not recorded'), p.provider_name,
               COUNT(DISTINCT IF(s.attendance_dip = 1, s.trainee_id, NULL)),
               COUNT(DISTINCT IF(s.assessment_lag = 1, s.trainee_id, NULL)),
               COUNT(DISTINCT IF(s.attendance_dip = 1 OR s.assessment_lag = 1, s.trainee_id, NULL)),
               COUNT(DISTINCT s.trainee_id)
        FROM signals s JOIN training_providers p USING (provider_id)
        LEFT JOIN districts d ON d.district_id = s.trainee_district_id
        GROUP BY p.provider_id, p.provider_name, d.district_id, d.district_name
        ORDER BY d.district_name, p.provider_name
        """, (rs, row) -> new DropoutSignal(rs.getString(1), rs.getString(2), rs.getString(3), rs.getLong(4),
            rs.getLong(5), rs.getLong(6), rs.getLong(7)), cohort.arguments(now));
  }

}
