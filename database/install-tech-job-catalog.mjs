import assert from 'node:assert/strict';
import { spawnSync } from 'node:child_process';
import { createHash } from 'node:crypto';
import { existsSync, readFileSync } from 'node:fs';

const [catalog, ...extra] = process.argv.slice(2);
assert(['SIH26135', 'SIH26135_TEST'].includes(catalog) && !extra.length, 'Specify SIH26135 or SIH26135_TEST explicitly.');
const localTest = catalog === 'SIH26135_TEST';
const username = localTest ? process.env.SIH_TEST_DB_USERNAME : process.env.DB_USERNAME ?? process.env.SIH_TEST_DB_USERNAME;
const password = localTest ? process.env.SIH_TEST_DB_PASSWORD : process.env.DB_PASSWORD ?? process.env.SIH_TEST_DB_PASSWORD;
assert(username && password, 'Set the selected local database credentials.');
assert.match(username, /^[A-Za-z0-9_.-]+$/);

const { roles, levels, roleAliases, skillAliases, alternatives } = JSON.parse(readFileSync(
  new URL('./reference/tech-job-catalog.json', import.meta.url), 'utf8'));
assert.equal(roles.length, 100);
assert.equal(new Set(roles.map(role => role.code)).size, 100);
const key = value => value.normalize('NFKC').trim().toLowerCase();
const hex = value => `CONVERT(X'${Buffer.from(value, 'utf8').toString('hex')}' USING utf8mb4)`;
const code = name => 'TECH-SK-' + createHash('sha256').update(key(name)).digest('hex').slice(0, 20);
const canonicalAliases = new Map(Object.entries(skillAliases).flatMap(([name, aliases]) =>
  [name, ...aliases].map(alias => [key(alias), name])));
const canonical = name => canonicalAliases.get(key(name)) ?? name;
const skillNames = new Map();
function addSkill(value) {
  const name = canonical(value);
  if (!skillNames.has(key(name))) skillNames.set(key(name), name);
  return skillNames.get(key(name));
}

const links = roles.flatMap(role => {
  assert.equal(role.levels.length, levels.length);
  const bySkill = new Map();
  role.levels.forEach((names, rank) => names.forEach(name => bySkill.set(addSkill(name), levels[rank])));
  return [...bySkill].map(([name, level]) => [role.code, name, level]);
});
const groupLinks = Object.entries(alternatives).flatMap(([group, members]) =>
  members.map(member => [addSkill(group), addSkill(member)]));
const skillAliasRows = Object.entries(skillAliases).flatMap(([skill, aliases]) => aliases.map(alias => [addSkill(skill), alias]));
const roleAliasRows = roles.flatMap(role => (roleAliases[role.name] ?? []).map(alias => [role.code, alias]));
const records = rows => rows.map(row => '(' + row.map(hex).join(',') + ')').join(',\n');

const schema = readFileSync(new URL('./phase-44-tech-job-catalog.sql', import.meta.url), 'utf8');
const script = `
SELECT IF(LOWER(DATABASE())='${catalog.toLowerCase()}',1,JSON_EXTRACT('wrong catalog','$'));
${schema}
START TRANSACTION;
SET @active=(SELECT lifecycle_status_id FROM ref_lifecycle_status WHERE status_code='ACTIVE');
INSERT INTO sectors(sector_code,sector_name,lifecycle_status_id)
VALUES ('TECH-CATALOG','IT & Software',@active) ON DUPLICATE KEY UPDATE sector_id=sectors.sector_id;
SET @sector=(SELECT sector_id FROM sectors WHERE sector_name='IT & Software' AND deleted_at IS NULL AND lifecycle_status_id=@active);
INSERT INTO skill_categories(category_code,category_name,lifecycle_status_id)
VALUES ('TECH-CATALOG','Technology skills',@active) ON DUPLICATE KEY UPDATE skill_category_id=skill_categories.skill_category_id;
SET @category=(SELECT skill_category_id FROM skill_categories WHERE category_name='Technology skills' AND deleted_at IS NULL AND lifecycle_status_id=@active);

CREATE TEMPORARY TABLE workbook_roles(
  code VARCHAR(32) PRIMARY KEY, name VARCHAR(200) NOT NULL, role_id BIGINT UNSIGNED
) DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;
INSERT INTO workbook_roles(code,name) VALUES ${records(roles.map(role => [role.code, role.name]))};
UPDATE workbook_roles src LEFT JOIN tech_catalog_roles catalog ON catalog.catalog_code=src.code
SET src.role_id=COALESCE(catalog.job_role_id,
  (SELECT MIN(j.job_role_id) FROM job_roles j
   WHERE j.job_role_name=src.name AND j.deleted_at IS NULL AND j.lifecycle_status_id=@active));
INSERT INTO job_roles(job_role_code,job_role_name,sector_id,lifecycle_status_id)
SELECT code,name,@sector,@active FROM workbook_roles WHERE role_id IS NULL
ON DUPLICATE KEY UPDATE job_role_id=job_roles.job_role_id;
UPDATE workbook_roles src JOIN job_roles j ON j.job_role_code=src.code SET src.role_id=j.job_role_id WHERE src.role_id IS NULL;
INSERT INTO tech_catalog_roles(catalog_code,job_role_id)
SELECT code,role_id FROM workbook_roles ON DUPLICATE KEY UPDATE job_role_id=tech_catalog_roles.job_role_id;

CREATE TEMPORARY TABLE workbook_skills(
  code VARCHAR(32) NOT NULL, name VARCHAR(150) NOT NULL
) DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;
INSERT INTO workbook_skills VALUES ${records([...skillNames.values()].map(name => [code(name), name]))};
INSERT INTO skills(skill_code,skill_name,skill_category_id,lifecycle_status_id)
SELECT code,name,@category,@active FROM workbook_skills
ON DUPLICATE KEY UPDATE skill_id=skills.skill_id;

CREATE TEMPORARY TABLE workbook_targets(
  role_code VARCHAR(32), skill_name VARCHAR(150), level_code VARCHAR(32)
) DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;
INSERT INTO workbook_targets VALUES ${records(links)};
INSERT INTO job_role_skills(job_role_id,skill_id,required_skill_level_id,skill_importance_id)
SELECT roles.role_id,s.skill_id,l.skill_level_id,i.skill_importance_id
FROM workbook_targets src JOIN workbook_roles roles ON roles.code=src.role_code
JOIN skills s ON s.skill_name=src.skill_name AND s.deleted_at IS NULL AND s.lifecycle_status_id=@active
JOIN skill_levels l ON l.level_code=src.level_code
JOIN ref_skill_importance i ON i.importance_code=IF(src.level_code='EXPERT','OPTIONAL','IMPORTANT')
ON DUPLICATE KEY UPDATE skill_id=job_role_skills.skill_id;

CREATE TEMPORARY TABLE workbook_role_aliases(role_code VARCHAR(32), alias VARCHAR(200)) DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;
INSERT INTO workbook_role_aliases VALUES ${records(roleAliasRows)};
INSERT INTO career_role_aliases(alias,job_role_id)
SELECT a.alias,r.role_id FROM workbook_role_aliases a JOIN workbook_roles r ON r.code=a.role_code
ON DUPLICATE KEY UPDATE alias=career_role_aliases.alias;

CREATE TEMPORARY TABLE workbook_skill_aliases(skill_name VARCHAR(150), alias VARCHAR(150)) DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;
INSERT INTO workbook_skill_aliases VALUES ${records(skillAliasRows)};
INSERT INTO career_skill_aliases(alias,skill_id)
SELECT a.alias,s.skill_id FROM workbook_skill_aliases a JOIN skills s ON s.skill_name=a.skill_name
ON DUPLICATE KEY UPDATE alias=career_skill_aliases.alias;

CREATE TEMPORARY TABLE workbook_groups(group_name VARCHAR(150), member_name VARCHAR(150)) DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;
INSERT INTO workbook_groups VALUES ${records(groupLinks)};
INSERT INTO career_skill_alternatives(skill_id,alternative_skill_id)
SELECT g.skill_id,m.skill_id FROM workbook_groups src
JOIN skills g ON g.skill_name=src.group_name JOIN skills m ON m.skill_name=src.member_name
WHERE g.skill_id<>m.skill_id ON DUPLICATE KEY UPDATE skill_id=career_skill_alternatives.skill_id;

SET @catalog_roles=(SELECT COUNT(*) FROM workbook_roles w JOIN tech_catalog_roles c ON c.catalog_code=w.code
  JOIN job_roles r ON r.job_role_id=c.job_role_id AND r.deleted_at IS NULL AND r.lifecycle_status_id=@active);
SET @catalog_targets=(SELECT COUNT(*) FROM workbook_targets w JOIN workbook_roles r ON r.code=w.role_code
  JOIN skills s ON s.skill_name=w.skill_name AND s.deleted_at IS NULL AND s.lifecycle_status_id=@active
  JOIN job_role_skills j ON j.job_role_id=r.role_id AND j.skill_id=s.skill_id);
SELECT IF(@catalog_roles=${roles.length} AND @catalog_targets=${links.length},1,JSON_EXTRACT('incomplete catalog','$'));
COMMIT;
SELECT @catalog_roles,@catalog_targets;
`;

const defaults = ['C:/Program Files/MySQL/MySQL Server 8.0/bin/mysql.exe', 'C:/Program Files/MySQL/MySQL Server 8.4/bin/mysql.exe'];
const mysql = process.env.SIH_E2E_MYSQL ?? defaults.find(existsSync) ?? 'mysql';
const result = spawnSync(mysql, ['--no-defaults', '--protocol=TCP', '--host=127.0.0.1', '--port=3306', '--user=' + username,
  '--database=' + catalog, '--batch', '--raw', '--skip-column-names', '--default-character-set=utf8mb4', '--connect-timeout=5'], {
  env: { ...process.env, MYSQL_PWD: password }, input: script, encoding: 'utf8', timeout: 60_000, windowsHide: true,
});
assert.equal(result.status, 0, result.error?.message ?? result.stderr.trim());
const [catalogGuard, completeness, counts] = result.stdout.trim().split(/\r?\n/);
assert.equal(catalogGuard, '1');
assert.equal(completeness, '1');
const [roleCount, targetCount] = counts.split('\t').map(Number);
console.log(JSON.stringify({ catalog, roles: roleCount, skillTargets: targetCount, source: 'Tech Job Roles' }));
