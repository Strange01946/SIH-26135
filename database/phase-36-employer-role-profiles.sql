-- Apply to the selected catalog after employer, skills and job role tables.
CREATE TABLE IF NOT EXISTS employer_role_profiles (
  employer_id BIGINT UNSIGNED NOT NULL,
  job_role_id BIGINT UNSIGNED NOT NULL,
  PRIMARY KEY (employer_id, job_role_id),
  CONSTRAINT fk_employer_profile_employer FOREIGN KEY (employer_id) REFERENCES employers (employer_id) ON DELETE CASCADE,
  CONSTRAINT fk_employer_profile_role FOREIGN KEY (job_role_id) REFERENCES job_roles (job_role_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE IF NOT EXISTS employer_role_profile_skills (
  employer_id BIGINT UNSIGNED NOT NULL,
  job_role_id BIGINT UNSIGNED NOT NULL,
  skill_id BIGINT UNSIGNED NOT NULL,
  required_skill_level_id BIGINT UNSIGNED NOT NULL,
  PRIMARY KEY (employer_id, job_role_id, skill_id),
  CONSTRAINT fk_employer_profile_skill_profile FOREIGN KEY (employer_id, job_role_id)
    REFERENCES employer_role_profiles (employer_id, job_role_id) ON DELETE CASCADE,
  CONSTRAINT fk_employer_profile_skill_skill FOREIGN KEY (skill_id) REFERENCES skills (skill_id),
  CONSTRAINT fk_employer_profile_skill_level FOREIGN KEY (required_skill_level_id) REFERENCES skill_levels (skill_level_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;
