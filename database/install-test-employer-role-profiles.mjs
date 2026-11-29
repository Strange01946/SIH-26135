import { readFileSync } from 'node:fs';
import { sql } from '../frontend/e2e/support/database.mjs';

sql(readFileSync(new URL('./phase-36-employer-role-profiles.sql', import.meta.url), 'utf8'));
console.log('Installed employer role profiles in SIH26135_TEST.');
