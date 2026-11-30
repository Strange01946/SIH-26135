SET @recruitment_education_ddl = IF(
  EXISTS(SELECT 1 FROM information_schema.columns WHERE table_schema=DATABASE()
    AND table_name='job_recruitments' AND column_name='education_level_id'),
  'DO 0',
  'ALTER TABLE job_recruitments ADD COLUMN education_level_id BIGINT UNSIGNED NULL,
   ADD CONSTRAINT fk_recruitment_education_level FOREIGN KEY (education_level_id)
     REFERENCES ref_education_level(education_level_id)'
);
PREPARE recruitment_education_ddl FROM @recruitment_education_ddl;
EXECUTE recruitment_education_ddl;
DEALLOCATE PREPARE recruitment_education_ddl;
