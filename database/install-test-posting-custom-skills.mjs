import { readFileSync } from 'node:fs';
import { sql } from '../frontend/e2e/support/database.mjs';

sql(readFileSync(new URL('./phase-45-posting-custom-skills.sql', import.meta.url), 'utf8'));
console.log('Installed vacancy-specific custom skills in SIH26135_TEST.');
