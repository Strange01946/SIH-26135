package in.gov.sih.sih26135.repository.analytics.projection;

import java.math.BigDecimal;

/**
 * Analytical query projection record representing formal Query Q11 results
 * from dated pay observations on employment linked to a primary course.
 */
public record CourseWageProgressionProjection(
    Long courseId,
    String courseCode,
    String courseName,
    Long spellCount,
    BigDecimal avgFirstRecordedSalary,
    BigDecimal avgLatestRecordedSalary,
    BigDecimal avgSalaryChangePct,
    Long pairedTraineeCount,
    BigDecimal medianSalaryChangePct,
    BigDecimal medianFirstRecordedSalary,
    BigDecimal medianLatestRecordedSalary,
    Long firstPaySampleCount
) {}
