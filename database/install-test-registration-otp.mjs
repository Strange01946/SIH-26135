import { readFileSync } from 'node:fs';
import { sql } from '../frontend/e2e/support/database.mjs';

sql(readFileSync(new URL('./phase-47-registration-email-otp.sql', import.meta.url), 'utf8'));
console.log('Installed registration email verification in SIH26135_TEST.');
