import { readFileSync } from 'node:fs';
import { sql } from '../frontend/e2e/support/database.mjs';

sql(readFileSync(new URL('./phase-49-recruitment-invitations.sql', import.meta.url), 'utf8'));
console.log('Installed recruitment invitations in SIH26135_TEST.');
