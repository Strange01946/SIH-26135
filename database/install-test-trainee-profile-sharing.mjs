import { readFileSync } from 'node:fs';
import { sql } from '../frontend/e2e/support/database.mjs';

sql(readFileSync(new URL('./phase-37-trainee-profile-sharing.sql', import.meta.url), 'utf8'));
console.log('Installed trainee profile sharing in SIH26135_TEST.');
