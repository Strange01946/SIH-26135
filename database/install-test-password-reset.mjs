import { readFileSync } from 'node:fs';
import { sql } from '../frontend/e2e/support/database.mjs';

for (const name of ['phase-47-registration-email-otp.sql', 'phase-48-password-reset.sql']) {
  sql(readFileSync(new URL('./' + name, import.meta.url), 'utf8'));
}
console.log('Installed password recovery in SIH26135_TEST.');
