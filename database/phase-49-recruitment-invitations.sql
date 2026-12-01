CREATE TABLE IF NOT EXISTS trainee_open_to_work (
  trainee_id BIGINT UNSIGNED NOT NULL PRIMARY KEY,
  enabled_at DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
  FOREIGN KEY (trainee_id) REFERENCES trainees(trainee_id) ON DELETE CASCADE
) ENGINE=InnoDB;

CREATE TABLE IF NOT EXISTS recruitment_invitations (
  invitation_id BIGINT UNSIGNED NOT NULL AUTO_INCREMENT PRIMARY KEY,
  job_posting_id BIGINT UNSIGNED NOT NULL,
  trainee_id BIGINT UNSIGNED NOT NULL,
  status ENUM('PENDING','ACCEPTED','DECLINED') NOT NULL DEFAULT 'PENDING',
  invited_at DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
  responded_at DATETIME(6),
  UNIQUE KEY uk_recruitment_invitation_posting_trainee (job_posting_id,trainee_id),
  KEY ix_recruitment_invitation_inbox (trainee_id,invitation_id),
  FOREIGN KEY (job_posting_id) REFERENCES job_recruitments(job_posting_id) ON DELETE CASCADE,
  FOREIGN KEY (trainee_id) REFERENCES trainees(trainee_id) ON DELETE CASCADE
) ENGINE=InnoDB;
