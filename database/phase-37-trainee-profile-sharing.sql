-- Apply to the selected catalog after the trainee and career schema is installed.
CREATE TABLE IF NOT EXISTS trainee_profile_shares (
  trainee_id BIGINT UNSIGNED NOT NULL,
  share_token CHAR(64) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
  consent_version VARCHAR(50) CHARACTER SET ascii NOT NULL,
  skill_keys JSON NOT NULL,
  location_visibility VARCHAR(8) NOT NULL,
  open_to_work BOOLEAN NOT NULL DEFAULT FALSE,
  certificate_id BIGINT UNSIGNED NULL,
  PRIMARY KEY (trainee_id),
  UNIQUE KEY uk_trainee_profile_share_token (share_token),
  CONSTRAINT fk_profile_share_trainee FOREIGN KEY (trainee_id) REFERENCES trainees(trainee_id) ON DELETE CASCADE,
  CONSTRAINT fk_profile_share_certificate FOREIGN KEY (certificate_id) REFERENCES certifications(certification_id) ON DELETE SET NULL,
  CONSTRAINT ck_profile_share_location CHECK (location_visibility IN ('HIDDEN','STATE','DISTRICT'))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;
