SET @otp_reset_schema=IF(EXISTS (
  SELECT 1 FROM information_schema.columns WHERE table_schema=DATABASE()
    AND table_name='registration_otp_challenges' AND column_name='purpose'
), 'DO 0', 'ALTER TABLE registration_otp_challenges
  ADD COLUMN purpose ENUM(''REGISTRATION'',''PASSWORD_RESET'') NOT NULL DEFAULT ''REGISTRATION'',
  ADD COLUMN account_id BIGINT UNSIGNED NULL,
  ADD CONSTRAINT fk_otp_reset_account FOREIGN KEY (account_id) REFERENCES users(user_id) ON DELETE CASCADE');
PREPARE otp_reset_stmt FROM @otp_reset_schema;
EXECUTE otp_reset_stmt;
DEALLOCATE PREPARE otp_reset_stmt;

SET @otp_reset_session=IF(EXISTS (
  SELECT 1 FROM information_schema.columns WHERE table_schema=DATABASE()
    AND table_name='users' AND column_name='session_version'
), 'DO 0', 'ALTER TABLE users ADD COLUMN session_version BIGINT NOT NULL DEFAULT 0');
PREPARE otp_reset_stmt FROM @otp_reset_session;
EXECUTE otp_reset_stmt;
DEALLOCATE PREPARE otp_reset_stmt;
