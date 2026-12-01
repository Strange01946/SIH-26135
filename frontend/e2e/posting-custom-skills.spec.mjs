import { randomBytes } from 'node:crypto';
import { expect, test as liveTest } from './support/browser.mjs';
import { quote, sql } from './support/database.mjs';
import { cleanFixtures, seedFixtures } from './support/fixtures.mjs';

const postings = '/api/v1/employer/job-postings';
const auth = ({ accessToken }) => ({ Authorization: `Bearer ${accessToken}` });

const test = liveTest.extend({
  vacancyRun: async ({}, use) => {
    const id = 'p314_' + randomBytes(5).toString('hex');
    try {
      await use(seedFixtures(id));
    } finally {
      cleanFixtures(id);
    }
  },
});

async function data(response, status = 200) {
  const result = await response.json();
  expect(response.status(), result.message).toBe(status);
  return result.data;
}

function roleId(run) {
  return Number(sql(`SELECT job_role_id FROM job_roles WHERE job_role_code=${quote(run.id + '-role')};`));
}

function catalogSkills() {
  return sql('SELECT skill_id,skill_name FROM skills WHERE lifecycle_status_id=1 AND deleted_at IS NULL ORDER BY skill_id LIMIT 2;')
    .split('\n').map(row => row.split('\t')).map(([id, name]) => ({ id: Number(id), name }));
}

function vacancyInput(run, refs, role) {
  return {
    title: run.id + ' second custom vacancy', description: 'Maintain equipment and document the work.', jobRoleId: role,
    educationLevelId: refs.educationLevels[0].id, districtId: run.district, engagementTypeId: refs.engagementTypes[0].id,
    vacancies: 1, minimumPay: 18000, maximumPay: 22000, payFrequencyId: refs.payFrequencies[0].id, skills: [],
    rounds: [{ name: 'Interview', description: 'Review practical experience.' }],
  };
}

test('custom skills are searchable and visible to trainees on their own vacancy', async ({ page, request, smoke, vacancyRun: run }) => {
  const headers = auth(await smoke.signIn('employer', '/employer/vacancies', run));
  const refs = await data(await request.get('/api/v1/employer/reference-data', { headers }));
  const level = name => refs.skillLevels.find(item => item.label === name).id;
  const role = roleId(run);
  const [first, second] = catalogSkills();
  const original = { skills: [{ skillId: first.id, levelId: level('Basic') }, { skillId: second.id, levelId: level('Basic') }] };
  const profilePath = `/api/v1/employer/role-profiles/${role}`;
  const savedProfile = await data(await request.put(profilePath, { headers, data: original }));

  const skill = `Avionics calibration ${run.id}`;
  const title = run.id + ' custom vacancy';
  await page.getByRole('button', { name: 'New vacancy' }).click();
  const form = page.getByRole('dialog', { name: 'Publish a job vacancy' });
  await form.getByLabel('Vacancy title').fill(title);
  await form.getByLabel('Job description').fill('Maintain equipment and document the work.');
  await form.getByLabel('Job role', { exact: true }).selectOption(String(role));
  await form.getByLabel('Engagement type').selectOption({ index: 1 });
  await form.getByLabel('Required qualification').selectOption({ index: 1 });
  await form.getByLabel('Work district').selectOption(String(run.district));
  await form.getByLabel('Pay frequency').selectOption({ index: 1 });
  await form.getByLabel('Minimum pay (INR)').fill('18000');
  await form.getByLabel('Maximum pay (INR)').fill('22000');
  await form.getByLabel('Round 1 name').fill('Interview');
  await form.getByLabel('Round 1 description').fill('Review practical experience.');
  await form.getByRole('button', { name: 'Use saved role profile' }).click();
  await form.getByRole('button', { name: `Remove ${second.name}`, exact: true }).click();
  await form.getByLabel(`Level for ${first.name}`, { exact: true }).selectOption({ label: 'Intermediate' });

  await form.getByLabel('Custom skill name').fill(`  Avionics   calibration ${run.id}  `);
  await form.getByLabel('Custom skill level').selectOption({ label: 'Basic' });
  await form.getByRole('button', { name: 'Add custom skill' }).click();
  await form.getByLabel(`Level for ${skill}`, { exact: true }).selectOption({ label: 'Advanced' });
  await form.getByLabel('Custom skill name').fill(skill.toUpperCase());
  await form.getByLabel('Custom skill level').selectOption({ label: 'Basic' });
  await expect(form.getByRole('button', { name: 'Add custom skill' })).toBeDisabled();
  await form.getByLabel('Custom skill name').clear();

  const [posted] = await Promise.all([smoke.waitApi('POST', postings), form.getByRole('button', { name: 'Publish vacancy' }).click()]);
  const vacancy = await data(posted, 201);
  expect(vacancy.skills).toHaveLength(2);
  expect(vacancy.skills).toEqual(expect.arrayContaining([
    expect.objectContaining({ id: first.id, level: 'Intermediate', custom: false }),
    expect.objectContaining({ name: skill, level: 'Advanced', custom: true }),
  ]));
  expect(sql(`SELECT COUNT(*) FROM skills WHERE skill_name=${quote(skill)};`)).toBe('0');
  expect(sql(`SELECT skill_name FROM job_posting_custom_skills WHERE job_posting_id=${vacancy.id};`)).toBe(skill);
  await expect(page.getByRole('listitem').filter({ has: page.getByRole('heading', { name: title, exact: true }) })).toContainText(`${skill} · Advanced`);

  const refreshed = auth(await data(await request.post('/api/v1/auth/login', {
    data: { usernameOrEmail: run.users.employer, password: run.password },
  })));
  expect(await data(await request.get(profilePath, { headers: refreshed }))).toEqual(savedProfile);
  const employerMatches = await data(await request.get(postings, { headers: refreshed, params: { search: `avionics calibratoin ${run.id}` } }));
  expect(employerMatches.content.map(item => item.id)).toEqual([vacancy.id]);
  const input = vacancyInput(run, refs, role);
  const secondSkill = `Control bench ${run.id}`;
  const other = await data(await request.post(postings, { headers: refreshed, data: {
    ...input, customSkills: [{ name: secondSkill, levelId: level('Basic') }],
  } }), 201);
  expect(other.skills).toEqual([expect.objectContaining({ name: secondSkill, level: 'Basic', custom: true })]);
  await page.getByRole('button', { name: 'Sign Out' }).click();

  const trainee = auth(await smoke.signIn('trainee', '/trainee/jobs', run));
  await page.getByLabel('Search by job, employer, skill or location').fill(`avionics calibratoin ${run.id}`);
  const card = page.getByRole('listitem').filter({ has: page.getByRole('heading', { name: title, exact: true }) });
  await expect(page.getByRole('heading', { name: input.title, exact: true })).toHaveCount(0);
  await card.getByRole('button', { name: 'View vacancy and apply' }).click();
  const requirements = page.getByRole('dialog', { name: title }).getByRole('list', { name: 'Required skills' });
  await expect(requirements).toContainText(`${skill} · Advanced`);
  await expect(requirements).toContainText(`${first.name} · Intermediate`);
  await expect(requirements.getByRole('listitem')).toHaveCount(2);
  const traineeMatches = await data(await request.get('/api/v1/recruitment/vacancies', {
    headers: trainee, params: { search: secondSkill },
  }));
  expect(traineeMatches.content.map(item => item.id)).toEqual([other.id]);
});

test('vacancy-specific skill validation rejects duplicate names, invalid levels and an invalid total', async ({ request, vacancyRun: run }) => {
  const headers = auth(await data(await request.post('/api/v1/auth/login', {
    data: { usernameOrEmail: run.users.employer, password: run.password },
  })));
  const refs = await data(await request.get('/api/v1/employer/reference-data', { headers }));
  const input = vacancyInput(run, refs, roleId(run));
  const [catalog] = catalogSkills();
  const levelId = refs.skillLevels[0].id;
  const validCatalog = [{ skillId: catalog.id, levelId }];
  const custom = (name, level = levelId) => ({ name, levelId: level });
  const cases = [
    { customSkills: [] },
    { customSkills: [custom('Bench Calibration'), custom('  BENCH  CALIBRATION ')] },
    { skills: validCatalog, customSkills: [custom(catalog.name.toUpperCase())] },
    { customSkills: [custom('Bench calibration', Number.MAX_SAFE_INTEGER)] },
    { skills: validCatalog, customSkills: Array.from({ length: 20 }, (_, index) => custom(`Procedure ${index + 1}`)) },
  ];
  for (const override of cases) {
    const response = await request.post(postings, { headers, data: { ...input, ...override } });
    expect(response.status(), await response.text()).toBe(400);
  }
  expect(sql(`SELECT COUNT(*) FROM job_postings WHERE employer_id=${run.employer};`)).toBe('0');
});
