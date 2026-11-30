CREATE TABLE IF NOT EXISTS employment_updates (
  employment_update_id BIGINT UNSIGNED AUTO_INCREMENT PRIMARY KEY,
  employment_id BIGINT UNSIGNED NOT NULL,
  change_type ENUM('PROMOTION','DEMOTION','ROLE_CHANGE','LOCATION_CHANGE') NOT NULL,
  effective_date DATE NOT NULL,
  previous_value VARCHAR(300),
  new_value VARCHAR(300) NOT NULL,
  message VARCHAR(1000),
  recorded_by_user_id BIGINT UNSIGNED,
  recorded_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  KEY idx_employment_updates_employment (employment_id,effective_date,employment_update_id),
  CONSTRAINT fk_employment_update_employment FOREIGN KEY (employment_id)
    REFERENCES employment_records(employment_id) ON DELETE CASCADE,
  CONSTRAINT fk_employment_update_recorder FOREIGN KEY (recorded_by_user_id)
    REFERENCES users(user_id) ON DELETE SET NULL
);
