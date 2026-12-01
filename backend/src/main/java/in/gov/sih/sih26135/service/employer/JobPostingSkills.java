package in.gov.sih.sih26135.service.employer;

import in.gov.sih.sih26135.dto.employer.EmployerPortal.VacancySkill;
import java.util.List;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

@Component
class JobPostingSkills {
  static final String SEARCH_TERMS = """
      (SELECT JSON_ARRAYAGG(sk.skill_name) FROM job_posting_skills x
        JOIN skills sk USING (skill_id) WHERE x.job_posting_id=p.job_posting_id),
      (SELECT JSON_ARRAYAGG(x.skill_name) FROM job_posting_custom_skills x WHERE x.job_posting_id=p.job_posting_id)
      """;

  private final JdbcTemplate jdbc;

  JobPostingSkills(JdbcTemplate jdbc) {
    this.jdbc = jdbc;
  }

  List<VacancySkill> forPosting(long postingId) {
    return jdbc.query("""
        SELECT s.skill_id AS id,s.skill_name,l.level_name,FALSE AS is_custom FROM job_posting_skills x
        JOIN skills s USING (skill_id) JOIN skill_levels l ON l.skill_level_id=x.required_skill_level_id
        WHERE x.job_posting_id=?
        UNION ALL
        SELECT x.custom_skill_id,x.skill_name COLLATE utf8mb4_0900_ai_ci,l.level_name,TRUE FROM job_posting_custom_skills x
        JOIN skill_levels l ON l.skill_level_id=x.required_skill_level_id WHERE x.job_posting_id=?
        ORDER BY skill_name,is_custom,id
        """, (rs, row) -> new VacancySkill(rs.getLong(1), rs.getString(2), rs.getString(3), rs.getBoolean(4)), postingId, postingId);
  }
}
