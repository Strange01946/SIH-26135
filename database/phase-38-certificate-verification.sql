-- Apply to the selected catalog after the certifications table is installed.
CREATE TABLE IF NOT EXISTS certificate_verification_links (
  certification_id BIGINT UNSIGNED NOT NULL,
  verification_token CHAR(48) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
  PRIMARY KEY (certification_id),
  UNIQUE KEY uk_certificate_verification_link_token (verification_token),
  CONSTRAINT fk_certificate_verification_link FOREIGN KEY (certification_id)
    REFERENCES certifications (certification_id) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;
