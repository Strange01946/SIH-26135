package in.gov.sih.sih26135.service;

import static in.gov.sih.sih26135.service.MisEmploymentOutcomes.JOB_HISTORY;

import in.gov.sih.sih26135.dto.request.AnalyticsFilterCriteria;
import in.gov.sih.sih26135.util.AnalyticsCalculationUtils;
import java.math.BigDecimal;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@Transactional(readOnly = true)
public class SpecializedOutcomesService {
  public record SpecializedOutcomes(List<JobRetentionMilestone> retention, List<EmploymentFollowupCoverage> followups,
                                    List<JobGoalSkillGap> skillGaps, List<VacancySkillDemand> vacancySkillDemand,
                                    List<TrainingPriority> trainingPriorities,
                                    TrainingSuggestionChoices trainingChoices,
                                    UnemploymentOutcomes unemployment, List<ScopedUnemploymentReason> unemploymentReasons,
                                    List<ScopedEmploymentExit> exitReasons, EmploymentSeparations separations) {}
  public record JobRetentionMilestone(int months, long eligibleTrainees, long retainedTrainees, BigDecimal ratePct) {}
  public record EmploymentFollowupCoverage(String source, long scheduled, long due, long completed) {}
  public record JobGoalSkillGap(long skillId, String skill, long trainees, long missingLevels, long belowRequiredLevels) {}
  public record VacancySkillDemand(long skillId, String skill, long roleId, String role, String sector,
                                    long districtId, String district, String state,
                                    long postings, long openings, long upcomingBatches) {}
  public record TrainingPriority(long skillId, String skill, long districtId, String district, String state,
                                 long traineesWithGap, long postings, long openings, long upcomingBatches) {
    TrainingPriority combine(TrainingPriority other) {
      return new TrainingPriority(skillId, skill, districtId, district, state, traineesWithGap + other.traineesWithGap,
          postings + other.postings, openings + other.openings, 0);
    }
  }
  public record TrainingSuggestionChoices(long interested, long dismissed, long interestedAndEnrolled) {}
  public record UnemploymentOutcomes(long currentTrainees, long periods, long reemployedPeriods,
                                    BigDecimal averageDays, BigDecimal reemploymentRatePct) {}
  public record ScopedUnemploymentReason(String reason, long periods, long trainees, BigDecimal averageDays) {}
  public record ScopedEmploymentExit(String reason, String nature, long events, long trainees) {}
  public record EmploymentSeparations(long voluntary, long involuntary, long other) {}

  private static final String UNEMPLOYMENT_PERIODS = """
      , recorded_periods AS (
        SELECT u.*,s.status_code FROM candidates c JOIN trainee_unemployment_events u USING (trainee_id)
        JOIN ref_employment_status s ON s.employment_status_id=u.labour_status_id
        JOIN ref_record_verification_status v USING (record_verification_status_id)
        WHERE v.status_code<>'REJECTED' AND u.start_date<=CURRENT_DATE
      ), reemployment AS (
        SELECT u.*,
          COALESCE(successor.start_date,(SELECT MIN(j.start_date) FROM jobs j
            WHERE j.trainee_id=u.trainee_id AND NOT (j.employment_id <=> u.preceding_employment_id)
              AND j.start_date>=u.start_date AND (u.end_date IS NULL OR j.start_date<=u.end_date))) AS rehired_on
        FROM recorded_periods u LEFT JOIN jobs successor ON successor.employment_id=u.succeeding_employment_id
          AND successor.trainee_id=u.trainee_id AND successor.start_date>=u.start_date
        WHERE u.status_code='UNEMPLOYED'
      ), unemployment_periods AS (
        SELECT p.*,DATEDIFF(LEAST(CURRENT_DATE,COALESCE(p.end_date,CURRENT_DATE),
            COALESCE(p.rehired_on,CURRENT_DATE)),p.start_date) duration_days FROM reemployment p
      )
      """;

  private final JdbcTemplate jdbc;
  private final CareerSkillsService careerSkills;

  public SpecializedOutcomesService(JdbcTemplate jdbc, CareerSkillsService careerSkills) {
    this.jdbc = jdbc;
    this.careerSkills = careerSkills;
  }

  public SpecializedOutcomes report(AnalyticsFilterCriteria criteria) {
    var cohort = MisReportingCohort.from(criteria);
    var exits = exitReasons(cohort);
    var separations = new EmploymentSeparations(
        exits.stream().filter(e -> e.voluntary()).mapToLong(e -> e.row().events()).sum(),
        exits.stream().filter(e -> e.involuntary()).mapToLong(e -> e.row().events()).sum(),
        exits.stream().filter(e -> !e.voluntary() && !e.involuntary()).mapToLong(e -> e.row().events()).sum());
    var gaps = skillGaps(cohort);
    var demand = vacancySkillDemand(criteria);
    var priorities = new HashMap<>(gaps.priorities());
    demand.forEach(row -> priorities.merge(new CareerSkillsService.DistrictSkill(row.districtId(), row.skillId()),
        new TrainingPriority(row.skillId(), row.skill(), row.districtId(), row.district(), row.state(),
            0, row.postings(), row.openings(), 0), TrainingPriority::combine));
    Map<Long, Map<Long, String>> requestedSkills = new HashMap<>();
    priorities.values().forEach(row -> requestedSkills.computeIfAbsent(row.districtId(), ignored -> new HashMap<>())
        .put(row.skillId(), row.skill()));
    var training = careerSkills.upcomingCoverage(requestedSkills);
    var rankedPriorities = priorities.entrySet().stream().map(entry -> {
      var row = entry.getValue();
      return new TrainingPriority(row.skillId(), row.skill(), row.districtId(), row.district(), row.state(),
          row.traineesWithGap(), row.postings(), row.openings(), training.getOrDefault(entry.getKey(), 0L));
    }).sorted(Comparator.comparing((TrainingPriority row) -> row.upcomingBatches() > 0)
        .thenComparing(Comparator.comparingLong(TrainingPriority::traineesWithGap).reversed())
        .thenComparing(Comparator.comparingLong(TrainingPriority::openings).reversed())
        .thenComparing(TrainingPriority::skill).thenComparing(TrainingPriority::districtId)).toList();
    var matchedDemand = demand.stream().map(row -> new VacancySkillDemand(row.skillId(), row.skill(), row.roleId(), row.role(),
        row.sector(), row.districtId(), row.district(), row.state(), row.postings(), row.openings(),
        training.getOrDefault(new CareerSkillsService.DistrictSkill(row.districtId(), row.skillId()), 0L))).toList();
    return new SpecializedOutcomes(retention(cohort), followups(cohort), gaps.rows(), matchedDemand, rankedPriorities, trainingChoices(cohort),
        unemployment(cohort), unemploymentReasons(cohort), exits.stream().map(Exit::row).toList(), separations);
  }

  private List<VacancySkillDemand> vacancySkillDemand(AnalyticsFilterCriteria criteria) {
    var start = criteria.resolveEffectiveStartDate();
    var end = criteria.resolveEffectiveEndDate();
    var state = criteria.getStateId();
    var district = criteria.getDistrictId();
    var sector = criteria.getSectorId();
    return jdbc.query("""
        SELECT s.skill_id,s.skill_name,j.job_role_id,j.job_role_name,se.sector_name,
          d.district_id,d.district_name,st.state_name,COUNT(DISTINCT p.job_posting_id),
          COALESCE(SUM(p.vacancies),0)
        """ + PublishedSkillDemand.POSTINGS + """
        JOIN skills s USING (skill_id) JOIN sectors se ON se.sector_id=j.sector_id
        JOIN districts d ON d.district_id=p.district_id AND d.state_id=p.state_id
        JOIN states st ON st.state_id=d.state_id
        WHERE
        """ + PublishedSkillDemand.OPEN + """
          AND s.deleted_at IS NULL AND s.lifecycle_status_id=1
          AND (? IS NULL OR p.posted_date>=?) AND (? IS NULL OR p.posted_date<=?)
          AND (? IS NULL OR p.state_id=?) AND (? IS NULL OR p.district_id=?) AND (? IS NULL OR j.sector_id=?)
        GROUP BY s.skill_id,s.skill_name,j.job_role_id,j.job_role_name,se.sector_name,
          d.district_id,d.district_name,st.state_name
        ORDER BY COUNT(DISTINCT p.job_posting_id) DESC,s.skill_name,st.state_name,d.district_name,j.job_role_name
        """, (rs, row) -> new VacancySkillDemand(rs.getLong(1), rs.getString(2), rs.getLong(3), rs.getString(4),
            rs.getString(5), rs.getLong(6), rs.getString(7), rs.getString(8), rs.getLong(9), rs.getLong(10), 0),
        start, start, end, end, state, state, district, district, sector, sector);
  }

  private List<JobRetentionMilestone> retention(MisReportingCohort cohort) {
    return jdbc.query(cohort.sql() + ", " + MisEmploymentOutcomes.wageJobs("selected_training") + """
        , milestones AS (SELECT 3 months UNION ALL SELECT 6 UNION ALL SELECT 12)
        SELECT m.months,COUNT(DISTINCT j.trainee_id),
          COUNT(DISTINCT IF(j.ends_on IS NULL OR j.ends_on>=DATE_ADD(j.start_date,INTERVAL m.months MONTH),
            j.trainee_id,NULL))
        FROM milestones m LEFT JOIN wage_jobs j ON DATE_ADD(j.start_date,INTERVAL m.months MONTH)<=CURRENT_DATE
        GROUP BY m.months ORDER BY m.months
        """, (rs, row) -> new JobRetentionMilestone(rs.getInt(1), rs.getLong(2), rs.getLong(3),
            AnalyticsCalculationUtils.calculatePercentage(rs.getLong(3), rs.getLong(2))), cohort.arguments());
  }

  private List<EmploymentFollowupCoverage> followups(MisReportingCohort cohort) {
    return jdbc.query(cohort.sql() + MisSurveyAssignments.FACTS + """
        , sources AS (SELECT 'AUTOMATIC' source UNION ALL SELECT 'MANUAL')
        SELECT s.source,COUNT(a.source),COALESCE(SUM(a.assignment_state='DUE'),0),
          COALESCE(SUM(a.assignment_state='COMPLETED'),0)
        FROM sources s LEFT JOIN survey_assignments a ON a.source=s.source
          AND a.assignment_state<>'CANCELLED' AND
        """ + MisSurveyAssignments.EMPLOYMENT_PURPOSES + """
        GROUP BY s.source ORDER BY s.source
        """, (rs, row) -> new EmploymentFollowupCoverage(rs.getString(1), rs.getLong(2), rs.getLong(3),
            rs.getLong(4)), cohort.arguments(LatestCareerUpdate.CONSENT_CODE));
  }

  private GapSummary skillGaps(MisReportingCohort cohort) {
    Map<Long, JobGoalSkillGap> gaps = new HashMap<>();
    Map<CareerSkillsService.DistrictSkill, TrainingPriority> priorities = new HashMap<>();
    long after = 0;
    while (true) {
      var candidates = jdbc.query(cohort.sql() + """
          SELECT g.trainee_id,t.district_id,d.district_name,s.state_name
          FROM candidates c JOIN trainee_career_goals g USING (trainee_id) JOIN trainees t USING (trainee_id)
          LEFT JOIN districts d ON d.district_id=t.district_id LEFT JOIN states s ON s.state_id=t.state_id
          WHERE g.trainee_id>? AND (g.desired_job_role_id IS NOT NULL OR g.desired_job_title IS NOT NULL)
          ORDER BY g.trainee_id LIMIT 200
          """, (rs, row) -> new LocalCandidate(rs.getLong(1), rs.getObject(2, Long.class), rs.getString(3), rs.getString(4)),
          cohort.arguments(after));
      if (candidates.isEmpty()) break;
      var profiles = careerSkills.profiles(candidates.stream().map(LocalCandidate::id).toList());
      for (var candidate : candidates) {
        var profile = profiles.get(candidate.id());
        for (var requirement : profile.requirements()) {
          if (requirement.needsTraining()) {
            long missing = requirement.currentRank() == null ? 1 : 0;
            gaps.merge(requirement.skillId(), new JobGoalSkillGap(requirement.skillId(), requirement.skill(), 1,
                missing, 1 - missing), (left, right) -> new JobGoalSkillGap(left.skillId(), left.skill(),
                left.trainees() + right.trainees(), left.missingLevels() + right.missingLevels(),
                left.belowRequiredLevels() + right.belowRequiredLevels()));
            if (candidate.districtId() != null && candidate.district() != null && candidate.state() != null) {
              priorities.merge(new CareerSkillsService.DistrictSkill(candidate.districtId(), requirement.skillId()),
                  new TrainingPriority(requirement.skillId(), requirement.skill(), candidate.districtId(), candidate.district(),
                      candidate.state(), 1, 0, 0, 0), TrainingPriority::combine);
            }
          }
        }
      }
      after = candidates.get(candidates.size() - 1).id();
    }
    return new GapSummary(gaps.values().stream().sorted(Comparator.comparingLong(JobGoalSkillGap::trainees).reversed()
        .thenComparing(JobGoalSkillGap::skill).thenComparingLong(JobGoalSkillGap::skillId)).toList(), priorities);
  }

  private record LocalCandidate(long id, Long districtId, String district, String state) {}
  private record GapSummary(List<JobGoalSkillGap> rows, Map<CareerSkillsService.DistrictSkill, TrainingPriority> priorities) {}

  private TrainingSuggestionChoices trainingChoices(MisReportingCohort cohort) {
    return jdbc.queryForObject(cohort.sql() + """
        SELECT COALESCE(SUM(i.decision='INTERESTED'),0),COALESCE(SUM(i.decision='DISMISSED'),0),
          COALESCE(SUM(i.decision='INTERESTED' AND EXISTS (
            SELECT 1 FROM training_enrollments e
            WHERE e.trainee_id=i.trainee_id AND e.batch_id=i.batch_id AND e.deleted_at IS NULL
          )),0)
        FROM candidates c JOIN trainee_training_interests i USING (trainee_id)
        JOIN training_batches b USING (batch_id) WHERE b.deleted_at IS NULL
        """, (rs, row) -> new TrainingSuggestionChoices(rs.getLong(1), rs.getLong(2), rs.getLong(3)), cohort.arguments());
  }

  private UnemploymentOutcomes unemployment(MisReportingCohort cohort) {
    return jdbc.queryForObject(cohort.sql() + JOB_HISTORY + UNEMPLOYMENT_PERIODS + """
        , submitted_statuses AS (
          SELECT r.trainee_id,r.submitted_at,choice.option_code,
            ROW_NUMBER() OVER (PARTITION BY r.trainee_id ORDER BY r.submitted_at DESC,r.survey_response_id DESC) AS position
          FROM candidates c JOIN survey_responses r USING (trainee_id)
          JOIN surveys s USING (survey_id) JOIN ref_survey_response_status ss USING (survey_response_status_id)
          JOIN survey_response_answers a USING (survey_response_id)
          JOIN survey_questions q ON q.survey_question_id=a.survey_question_id AND q.question_code='WORK_STATUS'
          JOIN survey_question_options choice ON choice.survey_question_option_id=a.selected_option_id
          WHERE s.survey_code=? AND s.deleted_at IS NULL AND ss.is_submitted_flag=1 AND r.submitted_at IS NOT NULL
        ), current_statuses AS (
          SELECT CASE WHEN r.position=1 AND NOT EXISTS (SELECT 1 FROM jobs j
                WHERE j.trainee_id=c.trainee_id AND j.updated_at>=r.submitted_at
                  AND j.used_for_status AND j.source_code IN ('TRAINEE_DECLARATION','EMPLOYER_CONFIRMATION'))
              THEN r.option_code
              WHEN EXISTS (SELECT 1 FROM jobs j WHERE j.trainee_id=c.trainee_id AND j.is_current=1
                AND j.is_active_flag=1 AND j.used_for_status AND (j.ends_on IS NULL OR j.ends_on>=CURRENT_DATE)) THEN 'EMPLOYED'
              ELSE COALESCE((SELECT u.status_code FROM recorded_periods u
                WHERE u.trainee_id=c.trainee_id AND u.is_current=1 AND (u.end_date IS NULL OR u.end_date>=CURRENT_DATE)
                  AND NOT EXISTS (SELECT 1 FROM reemployment re WHERE re.unemployment_event_id=u.unemployment_event_id
                    AND re.rehired_on IS NOT NULL)
                ORDER BY u.start_date DESC,u.unemployment_event_id DESC LIMIT 1),c.profile_status)
            END AS status_code
          FROM candidates c LEFT JOIN submitted_statuses r ON r.trainee_id=c.trainee_id AND r.position=1
        )
        SELECT (SELECT COUNT(*) FROM current_statuses WHERE status_code='UNEMPLOYED'),
          COUNT(*),COUNT(rehired_on),ROUND(AVG(duration_days),2) FROM unemployment_periods
        """, (rs, row) -> new UnemploymentOutcomes(rs.getLong(1), rs.getLong(2), rs.getLong(3),
            rs.getBigDecimal(4), AnalyticsCalculationUtils.calculatePercentage(rs.getLong(3), rs.getLong(2))),
        cohort.arguments(LatestCareerUpdate.SURVEY_CODE));
  }

  private List<ScopedUnemploymentReason> unemploymentReasons(MisReportingCohort cohort) {
    return jdbc.query(cohort.sql() + JOB_HISTORY + UNEMPLOYMENT_PERIODS + """
        SELECT r.reason_name,COUNT(*),COUNT(DISTINCT p.trainee_id),ROUND(AVG(p.duration_days),2)
        FROM unemployment_periods p JOIN ref_unemployment_reason r USING (unemployment_reason_id)
        GROUP BY r.unemployment_reason_id,r.reason_name ORDER BY COUNT(*) DESC,r.reason_name
        """, (rs, row) -> new ScopedUnemploymentReason(rs.getString(1), rs.getLong(2), rs.getLong(3),
            rs.getBigDecimal(4)), cohort.arguments());
  }

  private List<Exit> exitReasons(MisReportingCohort cohort) {
    return jdbc.query(cohort.sql() + JOB_HISTORY + """
        SELECT COALESCE(r.reason_name,'Reason not reported'),COALESCE(n.nature_name,'Not classified'),
          COUNT(*),COUNT(DISTINCT j.trainee_id),MAX(n.is_voluntary_flag),MAX(n.is_involuntary_flag)
        FROM jobs j LEFT JOIN recorded_exits x USING (employment_id)
        LEFT JOIN ref_employment_exit_reason r ON r.employment_exit_reason_id=x.employment_exit_reason_id
        LEFT JOIN ref_separation_nature n ON n.separation_nature_id=x.separation_nature_id
        WHERE j.ends_on<=CURRENT_DATE
        GROUP BY r.employment_exit_reason_id,r.reason_name,n.separation_nature_id,n.nature_name
        ORDER BY COUNT(*) DESC,1,2
        """, (rs, row) -> new Exit(new ScopedEmploymentExit(rs.getString(1), rs.getString(2), rs.getLong(3),
            rs.getLong(4)), rs.getBoolean(5), rs.getBoolean(6)), cohort.arguments());
  }

  private record Exit(ScopedEmploymentExit row, boolean voluntary, boolean involuntary) {}
}
