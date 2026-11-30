import { readFileSync } from 'node:fs';
import { sql } from '../frontend/e2e/support/database.mjs';

sql(readFileSync(new URL('./phase-39-recruitment.sql', import.meta.url), 'utf8'));
sql(readFileSync(new URL('./phase-40-recruitment-education.sql', import.meta.url), 'utf8'));
sql(readFileSync(new URL('./phase-41-employment-updates.sql', import.meta.url), 'utf8'));
console.log('Installed recruitment workflow in SIH26135_TEST.');
