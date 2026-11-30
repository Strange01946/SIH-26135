import { readFileSync } from 'node:fs';
import { sql } from '../frontend/e2e/support/database.mjs';

sql(readFileSync(new URL('./phase-38-certificate-verification.sql', import.meta.url), 'utf8'));
console.log('Installed public certificate verification in SIH26135_TEST.');
