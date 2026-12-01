import { readFileSync } from 'node:fs';
import { sql } from '../frontend/e2e/support/database.mjs';

if (sql("SELECT COUNT(*) FROM information_schema.tables WHERE table_schema=DATABASE() AND table_name='trainee_documents';") === '0') {
  sql(readFileSync(new URL('./phase-42-trainee-documents.sql', import.meta.url), 'utf8'));
}
if (sql("SELECT COUNT(*) FROM information_schema.views WHERE table_schema=DATABASE() AND table_name='vw_trainee_effective_career_status';") === '0') {
  sql(readFileSync(new URL('./phase-43-trainee-document-checklist.sql', import.meta.url), 'utf8'));
}
if (sql("SELECT COUNT(*) FROM information_schema.columns WHERE table_schema=DATABASE() AND table_name='trainee_documents' AND column_name='proof_context';") === '0') {
  sql(readFileSync(new URL('./phase-46-trainee-document-status-rules.sql', import.meta.url), 'utf8'));
}
sql(readFileSync(new URL('./phase-50-current-status-document-proofs.sql', import.meta.url), 'utf8'));
console.log('Installed the trainee document checklist in SIH26135_TEST.');
