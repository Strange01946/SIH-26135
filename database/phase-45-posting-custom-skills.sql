CREATE TABLE IF NOT EXISTS job_posting_custom_skills (
  custom_skill_id BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
  job_posting_id BIGINT UNSIGNED NOT NULL,
  skill_name VARCHAR(150) NOT NULL,
  required_skill_level_id BIGINT UNSIGNED NOT NULL,
  PRIMARY KEY (custom_skill_id),
  UNIQUE KEY uk_posting_custom_skill_name (job_posting_id, skill_name),
  CONSTRAINT fk_posting_custom_skill_posting FOREIGN KEY (job_posting_id)
    REFERENCES job_postings (job_posting_id) ON DELETE CASCADE,
  CONSTRAINT fk_posting_custom_skill_level FOREIGN KEY (required_skill_level_id)
    REFERENCES skill_levels (skill_level_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_as_ci;
