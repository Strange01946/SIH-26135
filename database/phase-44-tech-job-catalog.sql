CREATE TABLE IF NOT EXISTS tech_catalog_roles (
  catalog_code VARCHAR(32) PRIMARY KEY,
  job_role_id BIGINT UNSIGNED NOT NULL UNIQUE,
  FOREIGN KEY (job_role_id) REFERENCES job_roles(job_role_id) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE IF NOT EXISTS career_role_aliases (
  alias VARCHAR(200) PRIMARY KEY,
  job_role_id BIGINT UNSIGNED NOT NULL,
  INDEX ix_career_role_alias_role(job_role_id),
  FOREIGN KEY (job_role_id) REFERENCES job_roles(job_role_id) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE IF NOT EXISTS career_skill_aliases (
  alias VARCHAR(150) PRIMARY KEY,
  skill_id BIGINT UNSIGNED NOT NULL,
  INDEX ix_career_skill_alias_skill(skill_id),
  FOREIGN KEY (skill_id) REFERENCES skills(skill_id) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE IF NOT EXISTS career_skill_alternatives (
  skill_id BIGINT UNSIGNED NOT NULL,
  alternative_skill_id BIGINT UNSIGNED NOT NULL,
  PRIMARY KEY (skill_id, alternative_skill_id),
  FOREIGN KEY (skill_id) REFERENCES skills(skill_id) ON DELETE CASCADE,
  FOREIGN KEY (alternative_skill_id) REFERENCES skills(skill_id) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;
