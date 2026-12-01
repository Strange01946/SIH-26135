CREATE TABLE IF NOT EXISTS trainee_documents (
  document_id BIGINT UNSIGNED AUTO_INCREMENT PRIMARY KEY,
  trainee_id BIGINT UNSIGNED NOT NULL,
  document_type VARCHAR(40) NOT NULL,
  label VARCHAR(100),
  media_type VARCHAR(32) NOT NULL,
  encrypted_file MEDIUMBLOB NOT NULL,
  version INT UNSIGNED NOT NULL DEFAULT 1,
  review_status ENUM('PENDING','VERIFIED','REJECTED') NOT NULL DEFAULT 'PENDING',
  submitted_at DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
  reviewed_at DATETIME(6),
  reviewed_by_user_id BIGINT UNSIGNED,
  rejection_reason VARCHAR(500),
  KEY idx_trainee_documents_status (trainee_id,review_status),
  KEY idx_trainee_documents_review_queue (review_status,submitted_at,document_id),
  CONSTRAINT fk_trainee_documents_trainee FOREIGN KEY (trainee_id) REFERENCES trainees(trainee_id) ON DELETE CASCADE,
  CONSTRAINT fk_trainee_documents_reviewer FOREIGN KEY (reviewed_by_user_id) REFERENCES users(user_id) ON DELETE SET NULL
);

CREATE OR REPLACE VIEW vw_trainee_document_status AS
SELECT trainee_id, SUM(review_status='VERIFIED')=COUNT(*) AS documents_verified
FROM trainee_documents GROUP BY trainee_id;
