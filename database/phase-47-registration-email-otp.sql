CREATE TABLE IF NOT EXISTS registration_otp_challenges (
  email_key BINARY(32) PRIMARY KEY,
  challenge_id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL UNIQUE,
  request_key BINARY(32) NOT NULL,
  code_hash BINARY(32) NOT NULL,
  verification_hash BINARY(32),
  state ENUM('PENDING','SENT','VERIFIED','CONSUMED','FAILED') NOT NULL,
  failed_attempts TINYINT UNSIGNED NOT NULL DEFAULT 0,
  expires_at DATETIME(6) NOT NULL,
  resend_at DATETIME(6) NOT NULL,
  KEY ix_registration_otp_expiry (expires_at),
  CONSTRAINT chk_registration_otp_attempts CHECK (failed_attempts <= 5)
) ENGINE=InnoDB;

CREATE TABLE IF NOT EXISTS registration_otp_rate_limits (
  limiter_key BINARY(32) PRIMARY KEY,
  window_started_at DATETIME(6) NOT NULL,
  send_count SMALLINT UNSIGNED NOT NULL,
  KEY ix_registration_otp_rate_window (window_started_at)
) ENGINE=InnoDB;
