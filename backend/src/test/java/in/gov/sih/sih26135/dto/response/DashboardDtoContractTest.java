package in.gov.sih.sih26135.dto.response;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

@DisplayName("Dashboard Response DTO Contract and Serialization Tests")
class DashboardDtoContractTest {

  private ObjectMapper objectMapper;

  @BeforeEach
  void setUp() {
    objectMapper = new ObjectMapper();
    objectMapper.registerModule(new JavaTimeModule());
  }

  @Test
  @DisplayName("DashboardKpiStripResponse: instantiation, getters, and JSON roundtrip")
  void testDashboardKpiStripResponseContract() throws Exception {
    DashboardKpiStripResponse dto = new DashboardKpiStripResponse(
        1000L,
        1200L,
        950L,
        800L,
        750L,
        600L,
        550L,
        520L,
        500L,
        480L,
        30L,
        10L,
        new BigDecimal("66.67"),
        new BigDecimal("62.50"),
        new BigDecimal("45.83"),
        new BigDecimal("41.67")
    );

    assertThat(dto.traineeCount()).isEqualTo(1000L);
    assertThat(dto.enrollmentCount()).isEqualTo(1200L);
    assertThat(dto.enrolledTraineeCount()).isEqualTo(950L);
    assertThat(dto.completedEnrollmentCount()).isEqualTo(800L);
    assertThat(dto.certifiedEnrollmentCount()).isEqualTo(750L);
    assertThat(dto.placementCount()).isEqualTo(600L);
    assertThat(dto.joinedPlacementCount()).isEqualTo(550L);
    assertThat(dto.employmentSpellCount()).isEqualTo(520L);
    assertThat(dto.employedTraineeCount()).isEqualTo(500L);
    assertThat(dto.currentEmploymentSpellCount()).isEqualTo(480L);
    assertThat(dto.currentSelfEmploymentCount()).isEqualTo(30L);
    assertThat(dto.currentApprenticeshipCount()).isEqualTo(10L);
    assertThat(dto.completionRatePct()).isEqualByComparingTo(new BigDecimal("66.67"));
    assertThat(dto.certificationRatePct()).isEqualByComparingTo(new BigDecimal("62.50"));
    assertThat(dto.placementRatePct()).isEqualByComparingTo(new BigDecimal("45.83"));
    assertThat(dto.employmentRatePct()).isEqualByComparingTo(new BigDecimal("41.67"));

    String json = objectMapper.writeValueAsString(dto);
    assertThat(json).contains("\"traineeCount\":1000");
    assertThat(json).contains("\"completionRatePct\":66.67");

    DashboardKpiStripResponse deserialized = objectMapper.readValue(json, DashboardKpiStripResponse.class);
    assertThat(deserialized).isEqualTo(dto);
  }

  @Test
  @DisplayName("PipelineFunnelResponse: instantiation, getters, and JSON roundtrip")
  void testPipelineFunnelResponseContract() throws Exception {
    PipelineFunnelResponse dto = new PipelineFunnelResponse(
        5000L,
        4200L,
        3800L,
        3000L,
        2800L,
        new BigDecimal("84.00"),
        new BigDecimal("76.00"),
        new BigDecimal("60.00"),
        new BigDecimal("56.00")
    );

    assertThat(dto.enrollmentCount()).isEqualTo(5000L);
    assertThat(dto.completedCount()).isEqualTo(4200L);
    assertThat(dto.certifiedCount()).isEqualTo(3800L);
    assertThat(dto.joinedPlacementCount()).isEqualTo(3000L);
    assertThat(dto.employedCount()).isEqualTo(2800L);
    assertThat(dto.completionRatePct()).isEqualByComparingTo(new BigDecimal("84.00"));
    assertThat(dto.certificationRatePct()).isEqualByComparingTo(new BigDecimal("76.00"));
    assertThat(dto.placementRatePct()).isEqualByComparingTo(new BigDecimal("60.00"));
    assertThat(dto.employmentRatePct()).isEqualByComparingTo(new BigDecimal("56.00"));

    String json = objectMapper.writeValueAsString(dto);
    PipelineFunnelResponse deserialized = objectMapper.readValue(json, PipelineFunnelResponse.class);
    assertThat(deserialized).isEqualTo(dto);
  }

  @Test
  @DisplayName("LeaderboardResponse<T>: generic typing, immutability, and JSON roundtrip")
  void testLeaderboardResponseContract() throws Exception {
    record TestItem(Long id, String name, BigDecimal score) {}

    List<TestItem> originalList = new ArrayList<>();
    originalList.add(new TestItem(1L, "Alpha", new BigDecimal("98.50")));
    originalList.add(new TestItem(2L, "Beta", new BigDecimal("87.20")));

    LeaderboardResponse<TestItem> leaderboard = LeaderboardResponse.of("employmentRatePct", originalList);

    assertThat(leaderboard.rankingMetric()).isEqualTo("employmentRatePct");
    assertThat(leaderboard.totalItems()).isEqualTo(2L);
    assertThat(leaderboard.items()).hasSize(2);

    // Verify immutability: modifying original does not mutate leaderboard items
    originalList.add(new TestItem(3L, "Gamma", new BigDecimal("75.00")));
    assertThat(leaderboard.items()).hasSize(2);
    assertThat(leaderboard.totalItems()).isEqualTo(2L);

    // Verify null handling
    LeaderboardResponse<String> empty = LeaderboardResponse.of("count", null);
    assertThat(empty.items()).isEmpty();
    assertThat(empty.totalItems()).isEqualTo(0L);

    // Verify JSON roundtrip
    String json = objectMapper.writeValueAsString(leaderboard);
    LeaderboardResponse<TestItem> deserialized = objectMapper.readValue(
        json,
        new TypeReference<LeaderboardResponse<TestItem>>() {}
    );
    assertThat(deserialized.rankingMetric()).isEqualTo(leaderboard.rankingMetric());
    assertThat(deserialized.totalItems()).isEqualTo(leaderboard.totalItems());
    assertThat(deserialized.items()).isEqualTo(leaderboard.items());
  }

  @Test
  @DisplayName("TimeSeriesDataPointResponse: factories, date range, and JSON roundtrip")
  void testTimeSeriesDataPointResponseContract() throws Exception {
    // Count factory
    TimeSeriesDataPointResponse countPoint = TimeSeriesDataPointResponse.ofCount("2026-Q1", "enrollments", 350L);
    assertThat(countPoint.period()).isEqualTo("2026-Q1");
    assertThat(countPoint.metricName()).isEqualTo("enrollments");
    assertThat(countPoint.countValue()).isEqualTo(350L);
    assertThat(countPoint.decimalValue()).isNull();
    assertThat(countPoint.startDate()).isNull();
    assertThat(countPoint.endDate()).isNull();

    // Decimal factory
    TimeSeriesDataPointResponse decimalPoint = TimeSeriesDataPointResponse.ofDecimal("2026-Q1", "placementRatePct", new BigDecimal("72.50"));
    assertThat(decimalPoint.period()).isEqualTo("2026-Q1");
    assertThat(decimalPoint.decimalValue()).isEqualByComparingTo(new BigDecimal("72.50"));
    assertThat(decimalPoint.countValue()).isNull();

    // Full constructor with dates and dimension
    LocalDate start = LocalDate.of(2026, 1, 1);
    LocalDate end = LocalDate.of(2026, 3, 31);
    TimeSeriesDataPointResponse fullPoint = new TimeSeriesDataPointResponse(
        "2026-Q1",
        start,
        end,
        "salaries",
        null,
        new BigDecimal("35000.00"),
        "IT_SECTOR"
    );
    assertThat(fullPoint.dimension()).isEqualTo("IT_SECTOR");
    assertThat(fullPoint.startDate()).isEqualTo(start);
    assertThat(fullPoint.endDate()).isEqualTo(end);

    String json = objectMapper.writeValueAsString(fullPoint);
    TimeSeriesDataPointResponse deserialized = objectMapper.readValue(json, TimeSeriesDataPointResponse.class);
    assertThat(deserialized).isEqualTo(fullPoint);
  }

  @Test
  @DisplayName("RetentionCohortResponse: instantiation, null milestones, and JSON roundtrip")
  void testRetentionCohortResponseContract() throws Exception {
    RetentionCohortResponse dto = new RetentionCohortResponse(
        1000L,
        1000L,
        850L,
        new BigDecimal("85.00"),
        900L,
        720L,
        new BigDecimal("80.00"),
        500L,
        350L,
        new BigDecimal("70.00"),
        0L,
        0L,
        null // 36-month unobservable / unreached milestone
    );

    assertThat(dto.employmentSpellCount()).isEqualTo(1000L);
    assertThat(dto.observable6mCount()).isEqualTo(1000L);
    assertThat(dto.retained6mCount()).isEqualTo(850L);
    assertThat(dto.retention6mPct()).isEqualByComparingTo(new BigDecimal("85.00"));
    assertThat(dto.observable12mCount()).isEqualTo(900L);
    assertThat(dto.retained12mCount()).isEqualTo(720L);
    assertThat(dto.retention12mPct()).isEqualByComparingTo(new BigDecimal("80.00"));
    assertThat(dto.observable24mCount()).isEqualTo(500L);
    assertThat(dto.retained24mCount()).isEqualTo(350L);
    assertThat(dto.retention24mPct()).isEqualByComparingTo(new BigDecimal("70.00"));
    assertThat(dto.observable36mCount()).isEqualTo(0L);
    assertThat(dto.retained36mCount()).isEqualTo(0L);
    assertThat(dto.retention36mPct()).isNull();

    String json = objectMapper.writeValueAsString(dto);
    RetentionCohortResponse deserialized = objectMapper.readValue(json, RetentionCohortResponse.class);
    assertThat(deserialized).isEqualTo(dto);
  }

  @Test
  @DisplayName("DistributionBreakdownResponse: factories, dimension, auxiliary metric, and JSON roundtrip")
  void testDistributionBreakdownResponseContract() throws Exception {
    DistributionBreakdownResponse simple = DistributionBreakdownResponse.of(
        "WAGE",
        "Wage Employment",
        450L,
        new BigDecimal("75.00")
    );
    assertThat(simple.categoryCode()).isEqualTo("WAGE");
    assertThat(simple.categoryName()).isEqualTo("Wage Employment");
    assertThat(simple.count()).isEqualTo(450L);
    assertThat(simple.percentage()).isEqualByComparingTo(new BigDecimal("75.00"));
    assertThat(simple.dimension()).isNull();
    assertThat(simple.auxiliaryMetric()).isNull();

    DistributionBreakdownResponse dimensional = DistributionBreakdownResponse.of(
        "HIGH",
        "High Severity Gap",
        120L,
        new BigDecimal("20.00"),
        "TECHNICAL_SKILLS"
    );
    assertThat(dimensional.dimension()).isEqualTo("TECHNICAL_SKILLS");

    DistributionBreakdownResponse full = DistributionBreakdownResponse.of(
        "SECTOR_IT",
        "Information Technology",
        300L,
        new BigDecimal("50.00"),
        "INDUSTRY_VERTICAL",
        new BigDecimal("42500.00")
    );
    assertThat(full.auxiliaryMetric()).isEqualByComparingTo(new BigDecimal("42500.00"));

    String json = objectMapper.writeValueAsString(full);
    DistributionBreakdownResponse deserialized = objectMapper.readValue(json, DistributionBreakdownResponse.class);
    assertThat(deserialized).isEqualTo(full);
  }

  @Test
  @DisplayName("ProviderPerformanceResponse: instantiation, getters, and JSON roundtrip")
  void testProviderPerformanceResponseContract() throws Exception {
    ProviderPerformanceResponse dto = new ProviderPerformanceResponse(
        10L,
        "TP-001",
        "Apex Training Institute",
        1500L,
        1400L,
        1350L,
        1300L,
        1100L,
        1050L,
        new BigDecimal("90.00"),
        new BigDecimal("86.67"),
        new BigDecimal("73.33"),
        new BigDecimal("70.00"),
        250L,
        1
    );

    assertThat(dto.providerId()).isEqualTo(10L);
    assertThat(dto.providerCode()).isEqualTo("TP-001");
    assertThat(dto.providerName()).isEqualTo("Apex Training Institute");
    assertThat(dto.enrollmentCount()).isEqualTo(1500L);
    assertThat(dto.traineeCount()).isEqualTo(1400L);
    assertThat(dto.completedCount()).isEqualTo(1350L);
    assertThat(dto.certifiedCount()).isEqualTo(1300L);
    assertThat(dto.joinedPlacementCount()).isEqualTo(1100L);
    assertThat(dto.employedCount()).isEqualTo(1050L);
    assertThat(dto.completionRatePct()).isEqualByComparingTo(new BigDecimal("90.00"));
    assertThat(dto.certificationRatePct()).isEqualByComparingTo(new BigDecimal("86.67"));
    assertThat(dto.placementRatePct()).isEqualByComparingTo(new BigDecimal("73.33"));
    assertThat(dto.employmentRatePct()).isEqualByComparingTo(new BigDecimal("70.00"));
    assertThat(dto.activeBatchCapacity()).isEqualTo(250L);
    assertThat(dto.rank()).isEqualTo(1);

    String json = objectMapper.writeValueAsString(dto);
    assertThat(json).contains("\"providerCode\":\"TP-001\"");
    assertThat(json).contains("\"rank\":1");

    ProviderPerformanceResponse deserialized = objectMapper.readValue(json, ProviderPerformanceResponse.class);
    assertThat(deserialized).isEqualTo(dto);
  }

  @Test
  @DisplayName("CourseEmployabilityResponse: instantiation, getters, and JSON roundtrip")
  void testCourseEmployabilityResponseContract() throws Exception {
    CourseEmployabilityResponse dto = new CourseEmployabilityResponse(
        50L,
        "CRS-DATA-ENG",
        "Data Engineering Specialist",
        3L,
        "NSQF-5",
        "NSQF Level 5",
        5,
        800L,
        750L,
        720L,
        700L,
        600L,
        580L,
        new BigDecimal("90.00"),
        new BigDecimal("87.50"),
        new BigDecimal("75.00"),
        new BigDecimal("72.50"),
        new BigDecimal("10.00"),
        new BigDecimal("45000.00"),
        1
    );

    assertThat(dto.courseId()).isEqualTo(50L);
    assertThat(dto.courseCode()).isEqualTo("CRS-DATA-ENG");
    assertThat(dto.courseName()).isEqualTo("Data Engineering Specialist");
    assertThat(dto.qualificationLevelId()).isEqualTo(3L);
    assertThat(dto.qualificationLevelCode()).isEqualTo("NSQF-5");
    assertThat(dto.qualificationLevelName()).isEqualTo("NSQF Level 5");
    assertThat(dto.nsqfLevel()).isEqualTo(5);
    assertThat(dto.enrollmentCount()).isEqualTo(800L);
    assertThat(dto.traineeCount()).isEqualTo(750L);
    assertThat(dto.completedCount()).isEqualTo(720L);
    assertThat(dto.certifiedCount()).isEqualTo(700L);
    assertThat(dto.joinedPlacementCount()).isEqualTo(600L);
    assertThat(dto.employedCount()).isEqualTo(580L);
    assertThat(dto.completionRatePct()).isEqualByComparingTo(new BigDecimal("90.00"));
    assertThat(dto.certificationRatePct()).isEqualByComparingTo(new BigDecimal("87.50"));
    assertThat(dto.placementRatePct()).isEqualByComparingTo(new BigDecimal("75.00"));
    assertThat(dto.employmentRatePct()).isEqualByComparingTo(new BigDecimal("72.50"));
    assertThat(dto.dropoutRatePct()).isEqualByComparingTo(new BigDecimal("10.00"));
    assertThat(dto.avgStartingWage()).isEqualByComparingTo(new BigDecimal("45000.00"));
    assertThat(dto.rank()).isEqualTo(1);

    String json = objectMapper.writeValueAsString(dto);
    assertThat(json).contains("\"courseCode\":\"CRS-DATA-ENG\"");
    assertThat(json).contains("\"dropoutRatePct\":10.00");
    assertThat(json).contains("\"avgStartingWage\":45000.00");

    CourseEmployabilityResponse deserialized = objectMapper.readValue(json, CourseEmployabilityResponse.class);
    assertThat(deserialized).isEqualTo(dto);
  }

  @Test
  @DisplayName("EmployerHiringPerformanceResponse record contract and JSON serialization")
  void testEmployerHiringPerformanceResponseContract() throws Exception {
    EmployerHiringPerformanceResponse dto = new EmployerHiringPerformanceResponse(
        10L,
        "EMP-TATA",
        "Tata Consultancy Services",
        500L,
        450L,
        400L,
        new BigDecimal("80.00"),
        new BigDecimal("35000.00"),
        1
    );

    assertThat(dto.employerId()).isEqualTo(10L);
    assertThat(dto.employerCode()).isEqualTo("EMP-TATA");
    assertThat(dto.employerName()).isEqualTo("Tata Consultancy Services");
    assertThat(dto.placementCount()).isEqualTo(500L);
    assertThat(dto.traineeCount()).isEqualTo(450L);
    assertThat(dto.joinedCount()).isEqualTo(400L);
    assertThat(dto.joinRatePct()).isEqualByComparingTo(new BigDecimal("80.00"));
    assertThat(dto.avgJoiningSalary()).isEqualByComparingTo(new BigDecimal("35000.00"));
    assertThat(dto.rank()).isEqualTo(1);

    String json = objectMapper.writeValueAsString(dto);
    assertThat(json).contains("\"employerCode\":\"EMP-TATA\"");
    assertThat(json).contains("\"joinRatePct\":80.00");
    assertThat(json).contains("\"avgJoiningSalary\":35000.00");

    EmployerHiringPerformanceResponse deserialized =
        objectMapper.readValue(json, EmployerHiringPerformanceResponse.class);
    assertThat(deserialized).isEqualTo(dto);
  }

  @Test
  @DisplayName("WageProgressionResponse record contract and JSON serialization")
  void testWageProgressionResponseContract() throws Exception {
    WageProgressionResponse dto = new WageProgressionResponse(
        1000L,
        800L,
        750L,
        new BigDecimal("18000.00"),
        new BigDecimal("24000.00"),
        new BigDecimal("6000.00"),
        new BigDecimal("33.33")
    );

    assertThat(dto.employmentSpellCount()).isEqualTo(1000L);
    assertThat(dto.firstSalaryCount()).isEqualTo(800L);
    assertThat(dto.latestSalaryCount()).isEqualTo(750L);
    assertThat(dto.avgFirstRecordedSalary()).isEqualByComparingTo(new BigDecimal("18000.00"));
    assertThat(dto.avgLatestRecordedSalary()).isEqualByComparingTo(new BigDecimal("24000.00"));
    assertThat(dto.avgSalaryChangeAmount()).isEqualByComparingTo(new BigDecimal("6000.00"));
    assertThat(dto.avgSalaryChangePct()).isEqualByComparingTo(new BigDecimal("33.33"));

    String json = objectMapper.writeValueAsString(dto);
    assertThat(json).contains("\"employmentSpellCount\":1000");
    assertThat(json).doesNotContain("employmentWithSalaryRowCount");
    assertThat(json).contains("\"avgSalaryChangeAmount\":6000.00");
    assertThat(json).contains("\"avgSalaryChangePct\":33.33");

    WageProgressionResponse deserialized =
        objectMapper.readValue(json, WageProgressionResponse.class);
    assertThat(deserialized).isEqualTo(dto);
  }

  @Test
  @DisplayName("SalaryDistributionResponse record contract and JSON serialization")
  void testSalaryDistributionResponseContract() throws Exception {
    SalaryDistributionResponse dto = new SalaryDistributionResponse(
        "FROM_15K_TO_25K",
        "₹15,000–₹25,000",
        450L,
        new BigDecimal("45.00")
    );

    assertThat(dto.bracketCode()).isEqualTo("FROM_15K_TO_25K");
    assertThat(dto.bracketName()).isEqualTo("₹15,000–₹25,000");
    assertThat(dto.count()).isEqualTo(450L);
    assertThat(dto.percentage()).isEqualByComparingTo(new BigDecimal("45.00"));

    String json = objectMapper.writeValueAsString(dto);
    assertThat(json).contains("\"bracketCode\":\"FROM_15K_TO_25K\"");
    assertThat(json).contains("\"count\":450");
    assertThat(json).contains("\"percentage\":45.00");

    SalaryDistributionResponse deserialized =
        objectMapper.readValue(json, SalaryDistributionResponse.class);
    assertThat(deserialized).isEqualTo(dto);
  }

  @Test
  @DisplayName("EmploymentMixResponse record contract and JSON serialization")
  void testEmploymentMixResponseContract() throws Exception {
    EmploymentMixResponse dto = new EmploymentMixResponse(
        1000L,
        900L,
        700L,
        600L,
        200L,
        150L,
        50L,
        450L,
        150L,
        new BigDecimal("180.50"),
        new BigDecimal("120.00"),
        new BigDecimal("60.00"),
        new BigDecimal("20.00"),
        new BigDecimal("15.00"),
        new BigDecimal("5.00")
    );

    assertThat(dto.employmentSpellCount()).isEqualTo(1000L);
    assertThat(dto.traineeCount()).isEqualTo(900L);
    assertThat(dto.wageEmploymentSharePct()).isEqualByComparingTo(new BigDecimal("60.00"));
    assertThat(dto.selfEmploymentSharePct()).isEqualByComparingTo(new BigDecimal("20.00"));
    assertThat(dto.apprenticeshipSharePct()).isEqualByComparingTo(new BigDecimal("15.00"));
    assertThat(dto.internshipSharePct()).isEqualByComparingTo(new BigDecimal("5.00"));

    String json = objectMapper.writeValueAsString(dto);
    assertThat(json).contains("\"employmentSpellCount\":1000");
    assertThat(json).contains("\"wageEmploymentSharePct\":60.00");

    EmploymentMixResponse deserialized =
        objectMapper.readValue(json, EmploymentMixResponse.class);
    assertThat(deserialized).isEqualTo(dto);
  }

  @Test
  @DisplayName("EmploymentCategoryBreakdownResponse record contract and JSON serialization")
  void testEmploymentCategoryBreakdownResponseContract() throws Exception {
    EmploymentCategoryBreakdownResponse dto = new EmploymentCategoryBreakdownResponse(
        "WAGE_EMPLOYMENT",
        "Wage employment",
        true,
        false,
        false,
        false,
        600L,
        550L,
        450L,
        new BigDecimal("60.00"),
        new BigDecimal("210.00")
    );

    assertThat(dto.engagementTypeCode()).isEqualTo("WAGE_EMPLOYMENT");
    assertThat(dto.engagementTypeName()).isEqualTo("Wage employment");
    assertThat(dto.isWageEmployment()).isTrue();
    assertThat(dto.isSelfEmployment()).isFalse();
    assertThat(dto.spellCount()).isEqualTo(600L);
    assertThat(dto.sharePct()).isEqualByComparingTo(new BigDecimal("60.00"));
    assertThat(dto.avgDurationDays()).isEqualByComparingTo(new BigDecimal("210.00"));

    String json = objectMapper.writeValueAsString(dto);
    assertThat(json).contains("\"engagementTypeCode\":\"WAGE_EMPLOYMENT\"");
    assertThat(json).contains("\"sharePct\":60.00");

    EmploymentCategoryBreakdownResponse deserialized =
        objectMapper.readValue(json, EmploymentCategoryBreakdownResponse.class);
    assertThat(deserialized).isEqualTo(dto);
  }

  @Test
  @DisplayName("CourseWageProgressionResponse record contract and JSON serialization")
  void testCourseWageProgressionResponseContract() throws Exception {
    CourseWageProgressionResponse dto = new CourseWageProgressionResponse(
        101L,
        "CRS-JAVA",
        "Full Stack Java",
        200L,
        new BigDecimal("20000.00"),
        new BigDecimal("28000.00"),
        new BigDecimal("40.00"), 120L, new BigDecimal("35.00"),
        new BigDecimal("19000.00"), new BigDecimal("25500.00"), 120L
    );

    assertThat(dto.courseId()).isEqualTo(101L);
    assertThat(dto.courseCode()).isEqualTo("CRS-JAVA");
    assertThat(dto.courseName()).isEqualTo("Full Stack Java");
    assertThat(dto.spellCount()).isEqualTo(200L);
    assertThat(dto.avgFirstRecordedSalary()).isEqualByComparingTo(new BigDecimal("20000.00"));
    assertThat(dto.avgLatestRecordedSalary()).isEqualByComparingTo(new BigDecimal("28000.00"));
    assertThat(dto.avgSalaryChangePct()).isEqualByComparingTo(new BigDecimal("40.00"));

    String json = objectMapper.writeValueAsString(dto);
    assertThat(json).contains("\"courseCode\":\"CRS-JAVA\"");
    assertThat(json).contains("\"avgSalaryChangePct\":40.00");
    assertThat(json).contains("\"pairedTraineeCount\":120", "\"medianSalaryChangePct\":35.00");
    assertThat(json).contains("\"medianFirstRecordedSalary\":19000.00", "\"medianLatestRecordedSalary\":25500.00",
        "\"firstPaySampleCount\":120");

    CourseWageProgressionResponse deserialized =
        objectMapper.readValue(json, CourseWageProgressionResponse.class);
    assertThat(deserialized).isEqualTo(dto);
  }

  @Test
  @DisplayName("EconomicOutcomeSummaryResponse record contract and JSON serialization")
  void testEconomicOutcomeSummaryResponseContract() throws Exception {
    WageProgressionResponse wage = new WageProgressionResponse(
        100L, 80L, 75L,
        new BigDecimal("15000.00"), new BigDecimal("20000.00"),
        new BigDecimal("5000.00"), new BigDecimal("33.33")
    );
    SalaryDistributionResponse dist = new SalaryDistributionResponse(
        "BELOW_15K", "Below ₹15,000", 20L, new BigDecimal("25.00")
    );
    EmploymentMixResponse mix = new EmploymentMixResponse(
        100L, 90L, 70L, 60L, 20L, 15L, 5L, 45L, 15L,
        new BigDecimal("150.00"), new BigDecimal("100.00"),
        new BigDecimal("60.00"), new BigDecimal("20.00"),
        new BigDecimal("15.00"), new BigDecimal("5.00")
    );
    EmploymentCategoryBreakdownResponse cat = new EmploymentCategoryBreakdownResponse(
        "WAGE_EMPLOYMENT", "Wage employment", true, false, false, false,
        60L, 55L, 45L, new BigDecimal("60.00"), new BigDecimal("150.00")
    );
    CourseWageProgressionResponse course = new CourseWageProgressionResponse(
        10L, "CRS-10", "Course 10", 30L,
        new BigDecimal("15000.00"), new BigDecimal("21000.00"), new BigDecimal("40.00"), 25L, new BigDecimal("35.00"),
        new BigDecimal("14000.00"), new BigDecimal("19000.00"), 25L
    );

    EconomicOutcomeSummaryResponse summary = new EconomicOutcomeSummaryResponse(
        wage,
        List.of(dist),
        mix,
        List.of(cat),
        List.of(course)
    );

    assertThat(summary.wageProgression()).isEqualTo(wage);
    assertThat(summary.salaryDistribution()).hasSize(1);
    assertThat(summary.employmentMix()).isEqualTo(mix);
    assertThat(summary.categoryBreakdown()).hasSize(1);
    assertThat(summary.courseWageProgression()).hasSize(1);

    String json = objectMapper.writeValueAsString(summary);
    assertThat(json).contains("\"wageProgression\"");
    assertThat(json).contains("\"salaryDistribution\"");
    assertThat(json).contains("\"employmentMix\"");
    assertThat(json).contains("\"categoryBreakdown\"");
    assertThat(json).contains("\"courseWageProgression\"");

    EconomicOutcomeSummaryResponse deserialized =
        objectMapper.readValue(json, EconomicOutcomeSummaryResponse.class);
    assertThat(deserialized).isEqualTo(summary);
  }

  @Test
  @DisplayName("RetentionMilestoneResponse: instantiation, getters, and JSON roundtrip")
  void testRetentionMilestoneResponseContract() throws Exception {
    RetentionMilestoneResponse dto = new RetentionMilestoneResponse(
        "6_MONTHS",
        6,
        1000L,
        850L,
        new BigDecimal("85.00")
    );

    assertThat(dto.milestone()).isEqualTo("6_MONTHS");
    assertThat(dto.milestoneMonths()).isEqualTo(6);
    assertThat(dto.observableCount()).isEqualTo(1000L);
    assertThat(dto.retainedCount()).isEqualTo(850L);
    assertThat(dto.retentionRatePct()).isEqualByComparingTo(new BigDecimal("85.00"));

    String json = objectMapper.writeValueAsString(dto);
    assertThat(json).contains("\"milestone\":\"6_MONTHS\"");
    assertThat(json).contains("\"milestoneMonths\":6");
    assertThat(json).contains("\"observableCount\":1000");
    assertThat(json).contains("\"retainedCount\":850");
    assertThat(json).contains("\"retentionRatePct\":85.00");

    RetentionMilestoneResponse deserialized =
        objectMapper.readValue(json, RetentionMilestoneResponse.class);
    assertThat(deserialized).isEqualTo(dto);
  }

  @Test
  @DisplayName("LongitudinalRetentionResponse: instantiation, immutability, and JSON roundtrip")
  void testLongitudinalRetentionResponseContract() throws Exception {
    RetentionMilestoneResponse m6 = new RetentionMilestoneResponse(
        "6_MONTHS", 6, 1000L, 850L, new BigDecimal("85.00")
    );
    RetentionMilestoneResponse m12 = new RetentionMilestoneResponse(
        "12_MONTHS", 12, 800L, 640L, new BigDecimal("80.00")
    );
    RetentionCohortResponse cohort = new RetentionCohortResponse(
        1200L,
        1000L, 850L, new BigDecimal("85.00"),
        800L, 640L, new BigDecimal("80.00"),
        500L, 350L, new BigDecimal("70.00"),
        200L, 120L, new BigDecimal("60.00")
    );

    LongitudinalRetentionResponse dto = new LongitudinalRetentionResponse(
        1200L,
        cohort,
        List.of(m6, m12)
    );

    assertThat(dto.employmentSpellCount()).isEqualTo(1200L);
    assertThat(dto.cohortSummary()).isEqualTo(cohort);
    assertThat(dto.milestones()).hasSize(2);

    String json = objectMapper.writeValueAsString(dto);
    assertThat(json).contains("\"employmentSpellCount\":1200");
    assertThat(json).contains("\"cohortSummary\"");
    assertThat(json).contains("\"milestones\"");

    LongitudinalRetentionResponse deserialized =
        objectMapper.readValue(json, LongitudinalRetentionResponse.class);
    assertThat(deserialized).isEqualTo(dto);
  }

  @Test
  @DisplayName("UnemploymentSummaryResponse: instantiation, getters, and JSON roundtrip")
  void testUnemploymentSummaryResponseContract() throws Exception {
    UnemploymentSummaryResponse dto = new UnemploymentSummaryResponse(
        500L,
        450L,
        120L,
        280L,
        90L,
        new BigDecimal("145.50"),
        new BigDecimal("62.30"),
        new BigDecimal("56.00")
    );

    assertThat(dto.unemploymentPeriodCount()).isEqualTo(500L);
    assertThat(dto.traineeCount()).isEqualTo(450L);
    assertThat(dto.currentUnemploymentCount()).isEqualTo(120L);
    assertThat(dto.reemployedCount()).isEqualTo(280L);
    assertThat(dto.neverPrecededByEmploymentCount()).isEqualTo(90L);
    assertThat(dto.avgDurationDays()).isEqualByComparingTo(new BigDecimal("145.50"));
    assertThat(dto.avgOpenPeriodDurationDays()).isEqualByComparingTo(new BigDecimal("62.30"));
    assertThat(dto.reemploymentRatePct()).isEqualByComparingTo(new BigDecimal("56.00"));

    String json = objectMapper.writeValueAsString(dto);
    assertThat(json).contains("\"unemploymentPeriodCount\":500");
    assertThat(json).contains("\"reemploymentRatePct\":56.00");

    UnemploymentSummaryResponse deserialized =
        objectMapper.readValue(json, UnemploymentSummaryResponse.class);
    assertThat(deserialized).isEqualTo(dto);
  }

  @Test
  @DisplayName("UnemploymentReasonBreakdownResponse: instantiation, getters, and JSON roundtrip")
  void testUnemploymentReasonBreakdownResponseContract() throws Exception {
    UnemploymentReasonBreakdownResponse dto = new UnemploymentReasonBreakdownResponse(
        1L,
        "SKILL_MISMATCH",
        "Skill mismatch",
        150L,
        140L,
        35L,
        85L,
        new BigDecimal("120.00"),
        new BigDecimal("30.00"),
        new BigDecimal("56.67")
    );

    assertThat(dto.unemploymentReasonId()).isEqualTo(1L);
    assertThat(dto.unemploymentReasonCode()).isEqualTo("SKILL_MISMATCH");
    assertThat(dto.reasonName()).isEqualTo("Skill mismatch");
    assertThat(dto.periodCount()).isEqualTo(150L);
    assertThat(dto.traineeCount()).isEqualTo(140L);
    assertThat(dto.currentPeriodCount()).isEqualTo(35L);
    assertThat(dto.reemployedCount()).isEqualTo(85L);
    assertThat(dto.avgDurationDays()).isEqualByComparingTo(new BigDecimal("120.00"));
    assertThat(dto.sharePct()).isEqualByComparingTo(new BigDecimal("30.00"));
    assertThat(dto.reemploymentRatePct()).isEqualByComparingTo(new BigDecimal("56.67"));

    String json = objectMapper.writeValueAsString(dto);
    assertThat(json).contains("\"unemploymentReasonCode\":\"SKILL_MISMATCH\"");
    assertThat(json).contains("\"sharePct\":30.00");

    UnemploymentReasonBreakdownResponse deserialized =
        objectMapper.readValue(json, UnemploymentReasonBreakdownResponse.class);
    assertThat(deserialized).isEqualTo(dto);
  }

  @Test
  @DisplayName("SeparationAnalysisResponse: instantiation, getters, and JSON roundtrip")
  void testSeparationAnalysisResponseContract() throws Exception {
    SeparationAnalysisResponse dto = new SeparationAnalysisResponse(
        400L,
        250L,
        120L,
        30L,
        new BigDecimal("62.50"),
        new BigDecimal("30.00"),
        new BigDecimal("7.50"),
        new BigDecimal("2.08"),
        null
    );

    assertThat(dto.totalExitCount()).isEqualTo(400L);
    assertThat(dto.voluntaryExitCount()).isEqualTo(250L);
    assertThat(dto.involuntaryExitCount()).isEqualTo(120L);
    assertThat(dto.otherExitCount()).isEqualTo(30L);
    assertThat(dto.voluntaryExitSharePct()).isEqualByComparingTo(new BigDecimal("62.50"));
    assertThat(dto.involuntaryExitSharePct()).isEqualByComparingTo(new BigDecimal("30.00"));
    assertThat(dto.otherExitSharePct()).isEqualByComparingTo(new BigDecimal("7.50"));
    assertThat(dto.voluntaryToInvoluntaryRatio()).isEqualByComparingTo(new BigDecimal("2.08"));
    assertThat(dto.noticeComplianceRatePct()).isNull();

    String json = objectMapper.writeValueAsString(dto);
    assertThat(json).contains("\"totalExitCount\":400");
    assertThat(json).contains("\"voluntaryToInvoluntaryRatio\":2.08");

    SeparationAnalysisResponse deserialized =
        objectMapper.readValue(json, SeparationAnalysisResponse.class);
    assertThat(deserialized).isEqualTo(dto);
  }

  @Test
  @DisplayName("AttritionReasonBreakdownResponse: instantiation, getters, and JSON roundtrip")
  void testAttritionReasonBreakdownResponseContract() throws Exception {
    AttritionReasonBreakdownResponse dto = new AttritionReasonBreakdownResponse(
        1L,
        "BETTER_OPPORTUNITY",
        "Better opportunity",
        1L,
        "VOLUNTARY",
        "Voluntary resignation / quit",
        true,
        false,
        150L,
        140L,
        new BigDecimal("37.50")
    );

    assertThat(dto.employmentExitReasonId()).isEqualTo(1L);
    assertThat(dto.exitReasonCode()).isEqualTo("BETTER_OPPORTUNITY");
    assertThat(dto.exitReasonName()).isEqualTo("Better opportunity");
    assertThat(dto.separationNatureId()).isEqualTo(1L);
    assertThat(dto.separationNatureCode()).isEqualTo("VOLUNTARY");
    assertThat(dto.separationNatureName()).isEqualTo("Voluntary resignation / quit");
    assertThat(dto.isVoluntaryFlag()).isTrue();
    assertThat(dto.isInvoluntaryFlag()).isFalse();
    assertThat(dto.exitCount()).isEqualTo(150L);
    assertThat(dto.traineeCount()).isEqualTo(140L);
    assertThat(dto.sharePct()).isEqualByComparingTo(new BigDecimal("37.50"));

    String json = objectMapper.writeValueAsString(dto);
    assertThat(json).contains("\"exitReasonCode\":\"BETTER_OPPORTUNITY\"");
    assertThat(json).contains("\"isVoluntaryFlag\":true");

    AttritionReasonBreakdownResponse deserialized =
        objectMapper.readValue(json, AttritionReasonBreakdownResponse.class);
    assertThat(deserialized).isEqualTo(dto);
  }

  @Test
  @DisplayName("AttritionDashboardResponse: instantiation, immutability, and JSON roundtrip")
  void testAttritionDashboardResponseContract() throws Exception {
    UnemploymentSummaryResponse uSummary = new UnemploymentSummaryResponse(
        500L, 450L, 120L, 280L, 90L,
        new BigDecimal("145.50"), new BigDecimal("62.30"), new BigDecimal("56.00")
    );
    UnemploymentReasonBreakdownResponse uReason = new UnemploymentReasonBreakdownResponse(
        1L, "SKILL_MISMATCH", "Skill mismatch", 150L, 140L, 35L, 85L,
        new BigDecimal("120.00"), new BigDecimal("30.00"), new BigDecimal("56.67")
    );
    SeparationAnalysisResponse sep = new SeparationAnalysisResponse(
        400L, 250L, 120L, 30L,
        new BigDecimal("62.50"), new BigDecimal("30.00"), new BigDecimal("7.50"),
        new BigDecimal("2.08"), null
    );
    AttritionReasonBreakdownResponse aReason = new AttritionReasonBreakdownResponse(
        1L, "BETTER_OPPORTUNITY", "Better opportunity", 1L, "VOLUNTARY", "Voluntary resignation / quit",
        true, false, 150L, 140L, new BigDecimal("37.50")
    );

    AttritionDashboardResponse dashboard = new AttritionDashboardResponse(
        uSummary,
        List.of(uReason),
        sep,
        List.of(aReason)
    );

    assertThat(dashboard.unemploymentSummary()).isEqualTo(uSummary);
    assertThat(dashboard.unemploymentReasons()).hasSize(1);
    assertThat(dashboard.separationAnalysis()).isEqualTo(sep);
    assertThat(dashboard.exitReasons()).hasSize(1);

    String json = objectMapper.writeValueAsString(dashboard);
    assertThat(json).contains("\"unemploymentSummary\"");
    assertThat(json).contains("\"unemploymentReasons\"");
    assertThat(json).contains("\"separationAnalysis\"");
    assertThat(json).contains("\"exitReasons\"");

    AttritionDashboardResponse deserialized =
        objectMapper.readValue(json, AttritionDashboardResponse.class);
    assertThat(deserialized).isEqualTo(dashboard);
  }

  @Test
  @DisplayName("TopSkillGapResponse: instantiation, getters, and JSON roundtrip")
  void testTopSkillGapResponseContract() throws Exception {
    TopSkillGapResponse dto = new TopSkillGapResponse(
        10L,
        "SKILL-JAVA",
        "Java Enterprise Development",
        5L,
        "CRITICAL",
        120L,
        95L,
        78L,
        new BigDecimal("2.35")
    );

    assertThat(dto.skillId()).isEqualTo(10L);
    assertThat(dto.skillCode()).isEqualTo("SKILL-JAVA");
    assertThat(dto.skillName()).isEqualTo("Java Enterprise Development");
    assertThat(dto.skillGapSeverityId()).isEqualTo(5L);
    assertThat(dto.severityCode()).isEqualTo("CRITICAL");
    assertThat(dto.gapCount()).isEqualTo(120L);
    assertThat(dto.traineeCount()).isEqualTo(95L);
    assertThat(dto.currentGapCount()).isEqualTo(78L);
    assertThat(dto.avgGapLevelDelta()).isEqualByComparingTo(new BigDecimal("2.35"));

    String json = objectMapper.writeValueAsString(dto);
    assertThat(json).contains("\"skillCode\":\"SKILL-JAVA\"");
    assertThat(json).contains("\"severityCode\":\"CRITICAL\"");
    assertThat(json).contains("\"avgGapLevelDelta\":2.35");

    TopSkillGapResponse deserialized = objectMapper.readValue(json, TopSkillGapResponse.class);
    assertThat(deserialized).isEqualTo(dto);
  }

  @Test
  @DisplayName("SkillGapSeverityBreakdownResponse: instantiation, getters, and JSON roundtrip")
  void testSkillGapSeverityBreakdownResponseContract() throws Exception {
    SkillGapSeverityBreakdownResponse dto = new SkillGapSeverityBreakdownResponse(
        "CRITICAL",
        "Critical",
        150L,
        130L,
        140L,
        105L,
        new BigDecimal("37.50"),
        new BigDecimal("75.00")
    );

    assertThat(dto.severityCode()).isEqualTo("CRITICAL");
    assertThat(dto.severityName()).isEqualTo("Critical");
    assertThat(dto.currentGapCount()).isEqualTo(150L);
    assertThat(dto.traineeCount()).isEqualTo(130L);
    assertThat(dto.recommendationCount()).isEqualTo(140L);
    assertThat(dto.acceptedRecommendationCount()).isEqualTo(105L);
    assertThat(dto.sharePct()).isEqualByComparingTo(new BigDecimal("37.50"));
    assertThat(dto.acceptanceRatePct()).isEqualByComparingTo(new BigDecimal("75.00"));

    String json = objectMapper.writeValueAsString(dto);
    assertThat(json).contains("\"severityCode\":\"CRITICAL\"");
    assertThat(json).contains("\"sharePct\":37.50");
    assertThat(json).contains("\"acceptanceRatePct\":75.00");

    SkillGapSeverityBreakdownResponse deserialized =
        objectMapper.readValue(json, SkillGapSeverityBreakdownResponse.class);
    assertThat(deserialized).isEqualTo(dto);
  }

  @Test
  @DisplayName("SkillGapDashboardResponse: instantiation, immutability, and JSON roundtrip")
  void testSkillGapDashboardResponseContract() throws Exception {
    TopSkillGapResponse topGap = new TopSkillGapResponse(
        10L, "SKILL-JAVA", "Java Enterprise Development",
        5L, "CRITICAL", 120L, 95L, 78L, new BigDecimal("2.35")
    );

    SkillGapSeverityBreakdownResponse sev = new SkillGapSeverityBreakdownResponse(
        "CRITICAL", "Critical", 150L, 130L, 140L, 105L,
        new BigDecimal("37.50"), new BigDecimal("75.00")
    );

    SkillGapDashboardResponse dashboard = new SkillGapDashboardResponse(
        400L,
        320L,
        350L,
        260L,
        new BigDecimal("74.29"),
        List.of(topGap),
        List.of(sev)
    );

    assertThat(dashboard.totalCurrentGaps()).isEqualTo(400L);
    assertThat(dashboard.totalAffectedTrainees()).isEqualTo(320L);
    assertThat(dashboard.totalRecommendations()).isEqualTo(350L);
    assertThat(dashboard.totalAcceptedRecommendations()).isEqualTo(260L);
    assertThat(dashboard.overallAcceptanceRatePct()).isEqualByComparingTo(new BigDecimal("74.29"));
    assertThat(dashboard.topSkillGaps()).hasSize(1).containsExactly(topGap);
    assertThat(dashboard.severityBreakdown()).hasSize(1).containsExactly(sev);

    String json = objectMapper.writeValueAsString(dashboard);
    assertThat(json).contains("\"totalCurrentGaps\":400");
    assertThat(json).contains("\"overallAcceptanceRatePct\":74.29");
    assertThat(json).contains("\"topSkillGaps\"");
    assertThat(json).contains("\"severityBreakdown\"");

    SkillGapDashboardResponse deserialized =
        objectMapper.readValue(json, SkillGapDashboardResponse.class);
    assertThat(deserialized).isEqualTo(dashboard);
  }

  @Test
  @DisplayName("VerificationDashboardResponse and breakdown DTOs: instantiation, immutability, and JSON roundtrip")
  void testVerificationDashboardResponseContract() throws Exception {
    VerificationStatusBreakdownResponse statusItem = new VerificationStatusBreakdownResponse(
        "VERIFIED", "Verified", true, 500L, 450L, 480L, new BigDecimal("62.50")
    );

    VerificationMethodEfficacyResponse methodItem = new VerificationMethodEfficacyResponse(
        "GOVERNMENT_DATABASE", "Government / departmental database match",
        true, false, 300L, 280L, 270L, 20L, 10L,
        new BigDecimal("90.00"), new BigDecimal("37.50")
    );

    VerificationDashboardResponse dashboard = new VerificationDashboardResponse(
        800L, 750L, 700L, 500L, 350L, 150L, 100L, 50L, 0L,
        new BigDecimal("68.75"), new BigDecimal("62.50"), new BigDecimal("43.75"),
        new BigDecimal("18.75"), new BigDecimal("12.50"),
        List.of(statusItem), List.of(methodItem)
    );

    assertThat(dashboard.totalVerifications()).isEqualTo(800L);
    assertThat(dashboard.totalEmployments()).isEqualTo(750L);
    assertThat(dashboard.totalTrainees()).isEqualTo(700L);
    assertThat(dashboard.verifiedCount()).isEqualTo(500L);
    assertThat(dashboard.verificationSuccessRatePct()).isEqualByComparingTo(new BigDecimal("62.50"));
    assertThat(dashboard.statusBreakdown()).hasSize(1).containsExactly(statusItem);
    assertThat(dashboard.methodEfficacyBreakdown()).hasSize(1).containsExactly(methodItem);

    String json = objectMapper.writeValueAsString(dashboard);
    assertThat(json).contains("\"totalVerifications\":800");
    assertThat(json).contains("\"verificationSuccessRatePct\":62.50");
    assertThat(json).contains("\"statusBreakdown\"");
    assertThat(json).contains("\"methodEfficacyBreakdown\"");

    VerificationDashboardResponse deserialized =
        objectMapper.readValue(json, VerificationDashboardResponse.class);
    assertThat(deserialized).isEqualTo(dashboard);
  }

  @Test
  @DisplayName("FollowupDashboardResponse and wave/SLA DTOs: instantiation, immutability, and JSON roundtrip")
  void testFollowupDashboardResponseContract() throws Exception {
    FollowupWavePerformanceResponse waveItem = new FollowupWavePerformanceResponse(
        "MONTH_3", "3-month follow-up", 3, 200L, 190L, 150L, 30L, 20L, 0L,
        new BigDecimal("75.00"), new BigDecimal("10.00"), new BigDecimal("40.00")
    );

    FollowupSlaResponse sla = new FollowupSlaResponse(
        false, "SLA tracking deferred: schema unconfigured", null, null, null, null
    );

    FollowupDashboardResponse dashboard = new FollowupDashboardResponse(
        500L, 450L, 420L, 80L, 350L, 40L, 30L,
        new BigDecimal("70.00"), new BigDecimal("6.00"), new BigDecimal("84.00"),
        List.of(waveItem), sla
    );

    assertThat(dashboard.totalTasks()).isEqualTo(500L);
    assertThat(dashboard.totalTrainees()).isEqualTo(450L);
    assertThat(dashboard.contactSuccessRatePct()).isEqualByComparingTo(new BigDecimal("70.00"));
    assertThat(dashboard.slaPerformance().isAvailable()).isFalse();
    assertThat(dashboard.wavePerformance()).hasSize(1).containsExactly(waveItem);

    String json = objectMapper.writeValueAsString(dashboard);
    assertThat(json).contains("\"totalTasks\":500");
    assertThat(json).contains("\"contactSuccessRatePct\":70.00");
    assertThat(json).contains("\"slaPerformance\"");
    assertThat(json).contains("\"wavePerformance\"");

    FollowupDashboardResponse deserialized =
        objectMapper.readValue(json, FollowupDashboardResponse.class);
    assertThat(deserialized).isEqualTo(dashboard);
  }

  @Test
  @DisplayName("SurveyDashboardResponse and pipeline/satisfaction DTOs: instantiation, immutability, and JSON roundtrip")
  void testSurveyDashboardResponseContract() throws Exception {
    SurveyPurposePipelineResponse pipelineItem = new SurveyPurposePipelineResponse(
        "EMPLOYMENT_OUTCOME", "Employment outcome", null,
        250L, 230L, 200L, 50L, new BigDecimal("80.00"), new BigDecimal("50.00")
    );

    SurveySatisfactionResponse satisfaction = new SurveySatisfactionResponse(
        false, "Satisfaction rating metrics deferred: dynamic questions", null, null
    );

    SurveyDashboardResponse dashboard = new SurveyDashboardResponse(
        500L, 450L, 380L, 120L, new BigDecimal("76.00"),
        List.of(pipelineItem), satisfaction
    );

    assertThat(dashboard.totalResponseRows()).isEqualTo(500L);
    assertThat(dashboard.totalTrainees()).isEqualTo(450L);
    assertThat(dashboard.overallSubmissionRatePct()).isEqualByComparingTo(new BigDecimal("76.00"));
    assertThat(dashboard.satisfactionPerformance().isAvailable()).isFalse();
    assertThat(dashboard.purposePipeline()).hasSize(1).containsExactly(pipelineItem);

    String json = objectMapper.writeValueAsString(dashboard);
    assertThat(json).contains("\"totalResponseRows\":500");
    assertThat(json).contains("\"overallSubmissionRatePct\":76.00");
    assertThat(json).contains("\"purposePipeline\"");
    assertThat(json).contains("\"satisfactionPerformance\"");

    SurveyDashboardResponse deserialized =
        objectMapper.readValue(json, SurveyDashboardResponse.class);
    assertThat(deserialized).isEqualTo(dashboard);
  }
}
