CREATE TABLE IF NOT EXISTS job_recruitments (
  job_posting_id BIGINT UNSIGNED PRIMARY KEY,
  degree_name VARCHAR(200),
  stage ENUM('INTAKE','PAUSED','SELECTION','OFFERING','CLOSED') NOT NULL DEFAULT 'INTAKE',
  current_round SMALLINT UNSIGNED NOT NULL DEFAULT 0,
  CONSTRAINT fk_recruitment_posting FOREIGN KEY (job_posting_id)
    REFERENCES job_postings(job_posting_id) ON DELETE CASCADE
);

CREATE TABLE IF NOT EXISTS job_selection_rounds (
  job_posting_id BIGINT UNSIGNED NOT NULL,
  round_number SMALLINT UNSIGNED NOT NULL,
  round_name VARCHAR(120) NOT NULL,
  description VARCHAR(2000) NOT NULL,
  PRIMARY KEY (job_posting_id, round_number),
  CONSTRAINT fk_round_recruitment FOREIGN KEY (job_posting_id)
    REFERENCES job_recruitments(job_posting_id) ON DELETE CASCADE
);

CREATE TABLE IF NOT EXISTS recruitment_applications (
  job_application_id BIGINT UNSIGNED PRIMARY KEY,
  status ENUM('APPLIED','IN_REVIEW','REJECTED','WITHDRAWN','NO_SHOW','SELECTED','OFFERED',
    'OFFER_ACCEPTED','OFFER_DECLINED','JOINED','DID_NOT_JOIN','CANCELLED') NOT NULL DEFAULT 'APPLIED',
  candidate_name VARCHAR(250) NOT NULL,
  email VARCHAR(255) NOT NULL,
  phone VARCHAR(15),
  education VARCHAR(200) NOT NULL,
  degree_name VARCHAR(200),
  resume_name VARCHAR(200),
  resume_pdf MEDIUMBLOB,
  employment_id BIGINT UNSIGNED,
  CONSTRAINT fk_recruitment_application FOREIGN KEY (job_application_id)
    REFERENCES job_applications(job_application_id) ON DELETE CASCADE,
  CONSTRAINT fk_recruitment_employment FOREIGN KEY (employment_id)
    REFERENCES employment_records(employment_id) ON DELETE SET NULL
);

CREATE TABLE IF NOT EXISTS job_round_outcomes (
  job_application_id BIGINT UNSIGNED NOT NULL,
  round_number SMALLINT UNSIGNED NOT NULL,
  outcome ENUM('PASSED','REJECTED','NO_SHOW','WITHDRAWN') NOT NULL,
  message VARCHAR(2000),
  PRIMARY KEY (job_application_id, round_number),
  CONSTRAINT fk_round_outcome_application FOREIGN KEY (job_application_id)
    REFERENCES recruitment_applications(job_application_id) ON DELETE CASCADE
);

CREATE TABLE IF NOT EXISTS job_recruitment_offers (
  job_application_id BIGINT UNSIGNED PRIMARY KEY,
  pay DECIMAL(12,2) NOT NULL,
  salary_frequency_id BIGINT UNSIGNED NOT NULL,
  expected_joining_date DATE NOT NULL,
  deadline_utc DATETIME NOT NULL,
  accepted_at_utc DATETIME,
  message VARCHAR(2000),
  letter_name VARCHAR(200) NOT NULL,
  letter_pdf MEDIUMBLOB NOT NULL,
  CONSTRAINT fk_recruitment_offer_application FOREIGN KEY (job_application_id)
    REFERENCES recruitment_applications(job_application_id) ON DELETE CASCADE,
  CONSTRAINT fk_recruitment_offer_frequency FOREIGN KEY (salary_frequency_id)
    REFERENCES ref_salary_frequency(salary_frequency_id)
);
