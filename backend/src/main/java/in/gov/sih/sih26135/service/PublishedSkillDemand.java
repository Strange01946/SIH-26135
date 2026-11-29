package in.gov.sih.sih26135.service;

final class PublishedSkillDemand {
  private PublishedSkillDemand() {}

  static final String POSTINGS = """
      FROM job_posting_skills ps JOIN job_postings p USING (job_posting_id)
      JOIN job_roles j USING (job_role_id)
      JOIN ref_job_posting_status status USING (job_posting_status_id)
      JOIN employers employer USING (employer_id)
      """;

  static final String OPEN = """
      p.deleted_at IS NULL AND j.deleted_at IS NULL AND j.lifecycle_status_id=1
      AND employer.deleted_at IS NULL AND employer.lifecycle_status_id=1
      AND status.status_code='OPEN' AND p.posted_date<=CURRENT_DATE
      AND (p.closing_date IS NULL OR p.closing_date>=CURRENT_DATE)
      """;
}
