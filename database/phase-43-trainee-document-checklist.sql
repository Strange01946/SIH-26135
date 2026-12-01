SET @document_checklist_column = IF(EXISTS (
  SELECT 1 FROM information_schema.columns WHERE table_schema=DATABASE()
    AND table_name='trainee_documents' AND column_name='checklist_slot'
), 'DO 0', 'ALTER TABLE trainee_documents ADD COLUMN checklist_slot VARCHAR(32) NULL,
    ADD UNIQUE KEY uk_trainee_document_checklist_slot (trainee_id,checklist_slot)');
PREPARE document_checklist_stmt FROM @document_checklist_column;
EXECUTE document_checklist_stmt;
DEALLOCATE PREPARE document_checklist_stmt;

CREATE TABLE IF NOT EXISTS trainee_document_payslip_preferences (
  trainee_id BIGINT UNSIGNED PRIMARY KEY,
  applicable BOOLEAN NOT NULL,
  CONSTRAINT fk_document_payslip_trainee FOREIGN KEY (trainee_id) REFERENCES trainees(trainee_id) ON DELETE CASCADE
);

CREATE TABLE IF NOT EXISTS ref_education_document_checklist (
  education_code VARCHAR(32) NOT NULL,
  checklist_slot VARCHAR(32) NOT NULL,
  PRIMARY KEY (education_code,checklist_slot),
  CONSTRAINT fk_document_checklist_education FOREIGN KEY (education_code) REFERENCES ref_education_level(education_code)
);

-- ITI and diploma are separate education paths. Only the selected path's records are required.
INSERT IGNORE INTO ref_education_document_checklist (education_code,checklist_slot) VALUES
  ('SECONDARY','CLASS_10'),
  ('HIGHER_SECONDARY','CLASS_10'),('HIGHER_SECONDARY','CLASS_12'),
  ('ITI','CLASS_10'),('ITI','ITI_MARKSHEET'),
  ('DIPLOMA','CLASS_10'),('DIPLOMA','DIPLOMA_MARKSHEET'),
  ('GRADUATE','CLASS_10'),('GRADUATE','CLASS_12'),('GRADUATE','GRADUATE_MARKSHEET'),
  ('POSTGRADUATE','CLASS_10'),('POSTGRADUATE','CLASS_12'),('POSTGRADUATE','GRADUATE_MARKSHEET'),('POSTGRADUATE','POSTGRADUATE_MARKSHEET'),
  ('DOCTORATE','CLASS_10'),('DOCTORATE','CLASS_12'),('DOCTORATE','GRADUATE_MARKSHEET'),('DOCTORATE','POSTGRADUATE_MARKSHEET'),
  ('DOCTORATE','DOCTORATE_MARKSHEET'),('OTHER','OTHER_MARKSHEET');

-- Preserve previous files. Only migrate types that unambiguously meet a checklist item.
UPDATE trainee_documents d
JOIN (
  SELECT document_id,trainee_id,slot FROM (
    SELECT document_id,trainee_id,slot,ROW_NUMBER() OVER (
      PARTITION BY trainee_id,slot ORDER BY (review_status='VERIFIED') DESC,submitted_at DESC,document_id DESC
    ) AS slot_rank FROM (
      SELECT document_id,trainee_id,review_status,submitted_at,CASE
        WHEN document_type IN ('AADHAAR','PASSPORT','VOTER_ID','DRIVING_LICENSE') THEN 'IDENTITY'
        WHEN document_type IN ('BANK_CREDIT','PAYSLIP') THEN document_type
      END AS slot FROM trainee_documents WHERE checklist_slot IS NULL
    ) AS applicable_legacy WHERE slot IS NOT NULL
  ) AS ranked_legacy WHERE slot_rank=1
) legacy ON legacy.document_id=d.document_id
LEFT JOIN trainee_documents occupied ON occupied.trainee_id=legacy.trainee_id AND occupied.checklist_slot=legacy.slot
SET d.checklist_slot=legacy.slot WHERE occupied.document_id IS NULL;

CREATE OR REPLACE VIEW vw_trainee_resolved_career_status AS
SELECT t.trainee_id,COALESCE(job.employment_status_id,unemployment.labour_status_id,t.current_employment_status_id) AS status_id,
  CASE WHEN job.employment_status_id IS NOT NULL THEN 'EMPLOYMENT_RECORD'
    WHEN unemployment.labour_status_id IS NOT NULL THEN 'UNEMPLOYMENT_RECORD' ELSE 'PROFILE' END AS status_source
FROM trainees t
LEFT JOIN ref_employment_status job ON job.status_code=(
  SELECT CASE WHEN et.is_apprenticeship=1 THEN 'APPRENTICE'
    WHEN et.is_self_employment=1 THEN 'SELF_EMPLOYED' WHEN et.is_wage_employment=1 THEN 'WAGE_EMPLOYED' END
  FROM employment_records e JOIN ref_engagement_type et USING(engagement_type_id)
  JOIN ref_employment_spell_status es USING(employment_spell_status_id)
  JOIN ref_employment_info_source src USING(employment_info_source_id)
  JOIN ref_record_verification_status v USING(record_verification_status_id)
  WHERE e.trainee_id=t.trainee_id AND e.deleted_at IS NULL AND e.is_current=1 AND es.is_active_flag=1
    AND (et.is_apprenticeship=1 OR et.is_self_employment=1 OR et.is_wage_employment=1)
    AND (src.is_self_reported_flag=0 OR v.is_verified_flag=1
      OR (src.source_code='TRAINEE_DECLARATION' AND v.status_code='SELF_REPORTED'))
    AND v.status_code<>'REJECTED' AND e.start_date<=CURRENT_DATE AND (e.end_date IS NULL OR e.end_date>=CURRENT_DATE)
  ORDER BY e.start_date DESC,e.employment_id DESC LIMIT 1
)
LEFT JOIN trainee_unemployment_events unemployment ON unemployment.unemployment_event_id=(
  SELECT u.unemployment_event_id FROM trainee_unemployment_events u
  JOIN ref_employment_info_source src USING(employment_info_source_id)
  JOIN ref_record_verification_status v USING(record_verification_status_id)
  WHERE u.trainee_id=t.trainee_id AND u.is_current=1 AND u.start_date<=CURRENT_DATE AND (u.end_date IS NULL OR u.end_date>=CURRENT_DATE)
    AND (src.is_self_reported_flag=0 OR v.is_verified_flag=1) AND v.status_code<>'REJECTED'
  ORDER BY u.start_date DESC,u.unemployment_event_id DESC LIMIT 1
);

-- Prefer the latest submitted work-status report unless newer authoritative employment evidence exists.
CREATE OR REPLACE VIEW vw_trainee_effective_career_status AS
SELECT resolved.trainee_id,
  COALESCE(reported.employment_status_id,resolved.status_id) AS status_id,
  IF(reported.employment_status_id IS NOT NULL,'SELF_REPORTED',resolved.status_source) AS status_source
FROM vw_trainee_resolved_career_status resolved
LEFT JOIN survey_responses report ON report.survey_response_id=(
  SELECT r.survey_response_id FROM survey_responses r JOIN surveys s USING(survey_id)
  JOIN ref_survey_response_status rs USING(survey_response_status_id)
  WHERE r.trainee_id=resolved.trainee_id AND s.survey_code='SIH-CAREER-UPDATE' AND s.deleted_at IS NULL
    AND rs.is_submitted_flag=1 AND r.submitted_at IS NOT NULL
  ORDER BY r.submitted_at DESC,r.survey_response_id DESC LIMIT 1
) AND NOT EXISTS (
  SELECT 1 FROM employment_records e JOIN ref_employment_info_source src USING(employment_info_source_id)
  JOIN ref_record_verification_status v USING(record_verification_status_id)
  WHERE e.trainee_id=resolved.trainee_id AND e.deleted_at IS NULL AND e.updated_at>=report.submitted_at
    AND (src.source_code='EMPLOYER_CONFIRMATION' OR (src.source_code='TRAINEE_DECLARATION' AND v.status_code='SELF_REPORTED'))
)
LEFT JOIN ref_employment_status reported ON reported.status_code=(
  SELECT status_option.option_code FROM survey_response_answers work
  JOIN survey_questions q USING(survey_question_id)
  JOIN survey_question_options status_option ON status_option.survey_question_option_id=work.selected_option_id
  WHERE work.survey_response_id=report.survey_response_id AND q.question_code='WORK_STATUS'
  ORDER BY work.survey_question_id LIMIT 1
);

CREATE OR REPLACE VIEW vw_trainee_document_context AS
SELECT t.trainee_id,el.education_code,el.education_name,es.is_employed_flag AS employed,
  CASE WHEN es.is_employed_flag THEN p.applicable END AS payslip_applicable
FROM trainees t JOIN vw_trainee_effective_career_status career USING(trainee_id)
JOIN ref_employment_status es ON es.employment_status_id=career.status_id
LEFT JOIN ref_education_level el ON el.education_level_id=t.education_level_id
LEFT JOIN trainee_document_payslip_preferences p ON p.trainee_id=t.trainee_id
WHERE t.deleted_at IS NULL;

CREATE OR REPLACE VIEW vw_trainee_document_requirements AS
SELECT c.trainee_id,base.checklist_slot,
  CASE base.checklist_slot
    WHEN 'BANK_CREDIT' THEN IF(c.employed,'REQUIRED','NOT_APPLICABLE')
    WHEN 'PAYSLIP' THEN CASE WHEN NOT c.employed OR c.payslip_applicable=0 THEN 'NOT_APPLICABLE'
      WHEN c.payslip_applicable=1 THEN 'REQUIRED' ELSE 'CONFIRM_APPLICABILITY' END
    ELSE 'REQUIRED'
  END AS applicability
FROM vw_trainee_document_context c CROSS JOIN (
  SELECT CAST('IDENTITY' AS CHAR(32)) AS checklist_slot UNION ALL SELECT 'BANK_CREDIT'
  UNION ALL SELECT 'PF' UNION ALL SELECT 'PAYSLIP'
) base
UNION ALL
SELECT c.trainee_id,education.checklist_slot,'REQUIRED' AS applicability
FROM vw_trainee_document_context c JOIN ref_education_document_checklist education USING(education_code);

CREATE OR REPLACE VIEW vw_trainee_document_status AS
SELECT c.trainee_id, c.education_code IS NOT NULL AND NOT EXISTS (
  SELECT 1 FROM vw_trainee_document_requirements r
  LEFT JOIN trainee_documents d ON d.trainee_id=r.trainee_id AND d.checklist_slot=r.checklist_slot
  WHERE r.trainee_id=c.trainee_id AND (r.applicability='CONFIRM_APPLICABILITY'
    OR (r.applicability='REQUIRED' AND (d.document_id IS NULL OR d.review_status <> 'VERIFIED')))
) AS documents_verified
FROM vw_trainee_document_context c;
