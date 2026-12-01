-- Status proofs belong to the facts present when uploaded. Identity and marksheets remain profile documents.
SET @proof_context_ddl = IF(EXISTS (
  SELECT 1 FROM information_schema.columns WHERE table_schema=DATABASE()
    AND table_name='trainee_documents' AND column_name='proof_context'
), 'DO 0', 'ALTER TABLE trainee_documents
    ADD COLUMN proof_context VARCHAR(64) CHARACTER SET ascii COLLATE ascii_bin NOT NULL DEFAULT ''profile'',
    DROP INDEX uk_trainee_document_checklist_slot,
    ADD UNIQUE KEY uk_trainee_document_proof (trainee_id,checklist_slot,proof_context)');
PREPARE proof_context_stmt FROM @proof_context_ddl;
EXECUTE proof_context_stmt;
DEALLOCATE PREPARE proof_context_stmt;

-- Previous status proofs have no reliable link to a job, pay or enrollment. Keep them as history.
UPDATE trainee_documents SET proof_context='historical'
WHERE proof_context='profile' AND checklist_slot IN
  ('TRAINING_PROOF','PAYSLIP','BANK_CREDIT','BUSINESS_PROOF','APPRENTICESHIP_PROOF','STUDENT_PROOF');

CREATE OR REPLACE VIEW vw_trainee_resolved_career_status AS
SELECT t.trainee_id,COALESCE(job_status.employment_status_id,unemployment.labour_status_id,t.current_employment_status_id) AS status_id,
  CASE WHEN job_status.employment_status_id IS NOT NULL THEN 'EMPLOYMENT_RECORD'
    WHEN unemployment.labour_status_id IS NOT NULL THEN 'UNEMPLOYMENT_RECORD' ELSE 'PROFILE' END AS status_source,
  job.employment_id
FROM trainees t
LEFT JOIN employment_records job ON job.employment_id=(
  SELECT e.employment_id FROM employment_records e JOIN ref_engagement_type et USING(engagement_type_id)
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
LEFT JOIN ref_engagement_type kind ON kind.engagement_type_id=job.engagement_type_id
LEFT JOIN ref_employment_status job_status ON job_status.status_code=CASE WHEN kind.is_apprenticeship=1 THEN 'APPRENTICE'
  WHEN kind.is_self_employment=1 THEN 'SELF_EMPLOYED' WHEN kind.is_wage_employment=1 THEN 'WAGE_EMPLOYED' END
LEFT JOIN trainee_unemployment_events unemployment ON unemployment.unemployment_event_id=(
  SELECT u.unemployment_event_id FROM trainee_unemployment_events u
  JOIN ref_employment_info_source src USING(employment_info_source_id)
  JOIN ref_record_verification_status v USING(record_verification_status_id)
  WHERE u.trainee_id=t.trainee_id AND u.is_current=1 AND u.start_date<=CURRENT_DATE AND (u.end_date IS NULL OR u.end_date>=CURRENT_DATE)
    AND (src.is_self_reported_flag=0 OR v.is_verified_flag=1) AND v.status_code<>'REJECTED'
  ORDER BY u.start_date DESC,u.unemployment_event_id DESC LIMIT 1
);

-- Expose the report and job chosen by the existing career status precedence.
CREATE OR REPLACE VIEW vw_trainee_effective_career_status AS
SELECT resolved.trainee_id,COALESCE(reported.employment_status_id,resolved.status_id) AS status_id,
  IF(reported.employment_status_id IS NOT NULL,'SELF_REPORTED',resolved.status_source) AS status_source,
  IF(resolved.status_id=COALESCE(reported.employment_status_id,resolved.status_id),resolved.employment_id,NULL) AS employment_id,
  IF(reported.employment_status_id IS NOT NULL,report.survey_response_id,NULL) AS report_id,report.submitted_at AS reported_at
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
SELECT t.trainee_id,el.education_code,el.education_name,es.status_code AS employment_code,es.status_name AS employment_status,
  SHA2(JSON_ARRAY(es.status_code,career.employment_id,
    LOWER(REGEXP_REPLACE(TRIM(COALESCE(NULLIF(org.answer_text,''),NULLIF(job.reported_employer_name,''),employer.employer_name,'')), '[[:space:]]+', ' ')),
    COALESCE(since.date_value,job.start_date),
    IF(es.status_code='WAGE_EMPLOYED',CAST(COALESCE(income.numeric_value,pay.salary_amount,job.starting_salary) AS DECIMAL(12,2)),NULL),
    IF(es.status_code='WAGE_EMPLOYED',IF(income.numeric_value IS NULL,freq.frequency_code,'MONTHLY'),NULL),
    IF(es.status_code='WAGE_EMPLOYED',IF(income.numeric_value IS NULL,COALESCE(pay.currency_code,job.currency_code,'INR'),'INR'),NULL),
    previous_pay.salary_history_id),256) AS status_proof_context
FROM trainees t JOIN vw_trainee_effective_career_status career USING(trainee_id)
JOIN ref_employment_status es ON es.employment_status_id=career.status_id
LEFT JOIN ref_education_level el ON el.education_level_id=t.education_level_id
LEFT JOIN employment_records job ON job.employment_id=career.employment_id
LEFT JOIN employers employer ON employer.employer_id=job.employer_id
LEFT JOIN salary_history pay ON pay.salary_history_id=(
  SELECT w.salary_history_id FROM salary_history w JOIN ref_record_verification_status v USING(record_verification_status_id)
  WHERE es.status_code='WAGE_EMPLOYED' AND w.employment_id=job.employment_id
    AND v.status_code<>'REJECTED' AND w.effective_from<=CURRENT_DATE
  ORDER BY w.effective_from DESC,w.salary_history_id DESC LIMIT 1
)
-- Repeated observations of the same pay reuse the proof. A new period returning to an earlier amount does not.
LEFT JOIN salary_history previous_pay ON previous_pay.salary_history_id=(
  SELECT w.salary_history_id FROM salary_history w JOIN ref_record_verification_status v USING(record_verification_status_id)
  WHERE w.employment_id=pay.employment_id AND w.effective_from<pay.effective_from AND v.status_code<>'REJECTED'
    AND (w.salary_amount<>pay.salary_amount OR w.salary_frequency_id<>pay.salary_frequency_id OR w.currency_code<>pay.currency_code)
  ORDER BY w.effective_from DESC,w.salary_history_id DESC LIMIT 1
)
LEFT JOIN ref_salary_frequency freq ON freq.salary_frequency_id=COALESCE(pay.salary_frequency_id,job.salary_frequency_id)
LEFT JOIN survey_response_answers org ON org.survey_response_id=career.report_id AND org.survey_question_id=(
  SELECT q.survey_question_id FROM survey_questions q JOIN survey_responses r USING(survey_template_version_id)
  WHERE r.survey_response_id=career.report_id AND q.question_code='ORGANIZATION')
LEFT JOIN survey_response_answers since ON since.survey_response_id=career.report_id AND since.survey_question_id=(
  SELECT q.survey_question_id FROM survey_questions q JOIN survey_responses r USING(survey_template_version_id)
  WHERE r.survey_response_id=career.report_id AND q.question_code='CHANGE_DATE')
LEFT JOIN survey_response_answers income ON income.survey_response_id=career.report_id
  AND (pay.salary_history_id IS NULL OR pay.updated_at<career.reported_at) AND income.survey_question_id=(
  SELECT q.survey_question_id FROM survey_questions q JOIN survey_responses r USING(survey_template_version_id)
  WHERE r.survey_response_id=career.report_id AND q.question_code='MONTHLY_INCOME')
WHERE t.deleted_at IS NULL;

CREATE OR REPLACE VIEW vw_trainee_document_requirements AS
SELECT c.trainee_id,rule.checklist_slot,'REQUIRED' AS applicability,
  IF(rule.employment_code IS NULL,'profile',c.status_proof_context) AS proof_context
FROM vw_trainee_document_context c JOIN (
  SELECT CAST(NULL AS CHAR(32)) AS employment_code,CAST('IDENTITY' AS CHAR(32)) AS checklist_slot
  UNION ALL SELECT NULL,'PAN'
  UNION ALL SELECT 'IN_TRAINING','TRAINING_PROOF'
  UNION ALL SELECT 'WAGE_EMPLOYED','PAYSLIP'
  UNION ALL SELECT 'WAGE_EMPLOYED','BANK_CREDIT'
  UNION ALL SELECT 'SELF_EMPLOYED','BUSINESS_PROOF'
  UNION ALL SELECT 'APPRENTICE','APPRENTICESHIP_PROOF'
  UNION ALL SELECT 'IN_EDUCATION','STUDENT_PROOF'
) rule ON rule.employment_code IS NULL OR rule.employment_code=c.employment_code
UNION ALL
SELECT c.trainee_id,education.checklist_slot,'REQUIRED','profile'
FROM vw_trainee_document_context c JOIN ref_education_document_checklist education USING(education_code);

CREATE OR REPLACE VIEW vw_trainee_document_status AS
SELECT c.trainee_id,c.education_code IS NOT NULL AND NOT EXISTS (
  SELECT 1 FROM vw_trainee_document_requirements r
  LEFT JOIN trainee_documents d ON d.trainee_id=r.trainee_id AND d.checklist_slot=r.checklist_slot AND d.proof_context=r.proof_context
  WHERE r.trainee_id=c.trainee_id AND (d.document_id IS NULL OR d.review_status<>'VERIFIED')
) AS documents_verified
FROM vw_trainee_document_context c;
