-- Reuse an existing PAN submission if it can be matched to the new checklist item.
UPDATE trainee_documents d
JOIN (
  SELECT document_id,trainee_id,ROW_NUMBER() OVER (
    PARTITION BY trainee_id ORDER BY (review_status='VERIFIED') DESC,submitted_at DESC,document_id DESC
  ) AS preference
  FROM trainee_documents WHERE checklist_slot IS NULL AND document_type='PAN'
) legacy ON legacy.document_id=d.document_id AND legacy.preference=1
LEFT JOIN trainee_documents occupied ON occupied.trainee_id=legacy.trainee_id AND occupied.checklist_slot='PAN'
SET d.checklist_slot='PAN' WHERE occupied.document_id IS NULL;

CREATE OR REPLACE VIEW vw_trainee_document_context AS
SELECT t.trainee_id,el.education_code,el.education_name,
  es.status_code AS employment_code,es.status_name AS employment_status
FROM trainees t JOIN vw_trainee_effective_career_status career USING (trainee_id)
JOIN ref_employment_status es ON es.employment_status_id=career.status_id
LEFT JOIN ref_education_level el ON el.education_level_id=t.education_level_id
WHERE t.deleted_at IS NULL;

CREATE OR REPLACE VIEW vw_trainee_document_requirements AS
SELECT c.trainee_id,rule.checklist_slot,'REQUIRED' AS applicability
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
SELECT c.trainee_id,education.checklist_slot,'REQUIRED'
FROM vw_trainee_document_context c JOIN ref_education_document_checklist education USING (education_code);

CREATE OR REPLACE VIEW vw_trainee_document_status AS
SELECT c.trainee_id,c.education_code IS NOT NULL AND NOT EXISTS (
  SELECT 1 FROM vw_trainee_document_requirements r
  LEFT JOIN trainee_documents d ON d.trainee_id=r.trainee_id AND d.checklist_slot=r.checklist_slot
  WHERE r.trainee_id=c.trainee_id AND (d.document_id IS NULL OR d.review_status<>'VERIFIED')
) AS documents_verified
FROM vw_trainee_document_context c;
