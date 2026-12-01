import { randomBytes } from 'node:crypto';
import { expect, test as liveTest } from './support/browser.mjs';
import { sql } from './support/database.mjs';
import { cleanFixtures, seedFixtures } from './support/fixtures.mjs';

const career = '/api/v1/career-skills';
const employer = '/api/v1/employer';
const report = '/api/v1/dashboards/specialized/outcomes';
const exportPath = '/api/v1/analytics/export/specialized-outcomes';
const bookings = '/api/v1/venue-bookings';
const aliases = { java: 'javvaa backend dev', python: 'python backend developer' };

async function data(response, status = 200) {
  const payload = await response.json();
  expect(response.status(), payload.message).toBe(status);
  return payload.data;
}

async function login(request, run, role) {
  const session = await data(await request.post('/api/v1/auth/login', { data: {
    usernameOrEmail: run.users[role], password: run.password,
  } }));
  return { Authorization: `Bearer ${session.accessToken}` };
}

const test = liveTest.extend({
  catalogRun: async ({}, use) => {
    const id = 'p314_' + randomBytes(5).toString('hex');
    try {
      await use(seedFixtures(id));
    } finally {
      cleanFixtures(id);
    }
  },
});

test('trainee resolves skill aliases, uses self-reported proficiency first and keeps expert targets optional', async ({
  page, request, smoke, catalogRun: run,
}) => {
  expect(sql('SELECT COUNT(*) FROM tech_catalog_roles;')).toBe('100');
  await smoke.signIn('trainee', '/trainee/profile', run);
  const panel = page.getByRole('region', { name: 'My skills and job goal' });
  await panel.getByLabel('Search desired job role').fill(aliases.java);
  await expect(panel.getByLabel('Desired job role', { exact: true }).locator('option').filter({ hasText: /^java developer$/i })).toBeAttached();
  await panel.getByLabel('Desired job title', { exact: true }).fill(aliases.java);
  await panel.getByRole('button', { name: 'Add a skill' }).click();
  await panel.getByLabel('Skill name 1').fill('SpringBoot');
  await expect(panel.getByRole('button', { name: 'Spring Boot', exact: true })).toBeVisible();
  await panel.getByLabel('Skill level 1').selectOption({ label: 'Advanced' });
  await panel.getByRole('button', { name: 'Add a skill' }).click();
  await panel.getByLabel('Skill name 2').fill('Java Script');
  await panel.getByLabel('Skill level 2').selectOption({ label: 'Advanced' });
  const [saved] = await Promise.all([smoke.waitApi('PUT', career + '/me'),
    panel.getByRole('button', { name: 'Save skills and job goal' }).click()]);
  const profile = await data(saved);
  expect(profile.desiredJobTitle).toBe(aliases.java);
  const java = profile.requirements.find(item => item.skill.toLowerCase() === 'java');
  expect(java).toMatchObject({ requiredLevel: 'Advanced', needsTraining: true, source: 'UNRECORDED' });
  expect(profile.requirements.find(item => item.skill === 'Spring Boot')).toMatchObject({ needsTraining: false, source: 'SELF_REPORTED' });
  expect(profile.requirements.find(item => item.skill === 'Java internals')).toMatchObject({ requiredLevel: 'Expert', longTerm: true, needsTraining: false });
  await expect(panel.getByRole('listitem').filter({ hasText: 'Java internals' })).toContainText('Long-term target');

  const trainee = await login(request, run, 'trainee');
  const reference = await data(await request.get(career + '/reference', { headers: trainee }));
  const level = name => reference.levels.find(item => item.name === name).id;
  const duplicate = await request.put(career + '/me', { headers: trainee, data: {
    revision: profile.revision, desiredJobTitle: aliases.java, skills: [{ name: 'Core Java' }, { name: 'Java Language' }],
  } });
  expect(duplicate.status()).toBe(400);
  const own = await data(await request.put(career + '/me', { headers: trainee, data: {
    revision: profile.revision, desiredJobTitle: aliases.java, skills: [{ name: 'Core Java', levelId: level('Advanced') }],
  } }));
  expect(own.requirements.find(item => item.skillId === java.skillId)).toMatchObject({ source: 'SELF_REPORTED', needsTraining: false });
  const assessor = await login(request, run, 'assessor');
  await data(await request.put(`${career}/assessments/${run.assessment}/trainees/${run.trainee}`, { headers: assessor,
    data: { skillId: java.skillId, levelId: level('Intermediate') } }));
  sql(`
    INSERT INTO skills(skill_code,skill_name,skill_category_id,lifecycle_status_id)
    SELECT '${run.id}-career-skill','Core Java',skill_category_id,1 FROM skills
    WHERE skill_id=${java.skillId} AND NOT EXISTS(SELECT 1 FROM skills WHERE skill_name='Core Java');
    INSERT INTO trainee_skill_evidence(assessment_id,trainee_id,skill_id,skill_level_id,observed_at)
    SELECT ${run.assessment},${run.trainee},skill_id,${level('Advanced')},NOW()-INTERVAL 1 DAY
    FROM skills WHERE skill_name='Core Java';
  `);
  const staff = await login(request, run, 'admin');
  const reviewed = await data(await request.get(`${career}/trainees/${run.trainee}`, { headers: staff }));
  expect(reviewed.requirements.filter(item => item.skillId === java.skillId)).toEqual([
    expect.objectContaining({ needsTraining: false, currentLevel: 'Advanced', source: 'SELF_REPORTED' }),
  ]);
  expect(reviewed.evidence.filter(item => item.skillId === java.skillId)).toEqual([
    expect.objectContaining({ level: 'Intermediate', source: 'ASSESSMENT' }),
  ]);

  await page.reload();
  const javaGap = panel.getByRole('listitem').filter({ has: page.getByText(java.skill, { exact: true }) });
  await expect(javaGap).toContainText('Advanced (self-reported)');
  await expect(javaGap).toContainText('Meets level');
  await expect(panel.getByText(`${java.skill} · Intermediate`, { exact: true })).toBeVisible();

  await data(await request.put(`${career}/assessments/${run.assessment}/trainees/${run.trainee}`, { headers: assessor,
    data: { skillId: java.skillId, levelId: level('Advanced') } }));
  await panel.getByLabel('Skill level 1').selectOption({ label: 'Basic' });
  const [basicSave] = await Promise.all([smoke.waitApi('PUT', career + '/me'),
    panel.getByRole('button', { name: 'Save skills and job goal' }).click()]);
  const basic = await data(basicSave);
  expect(basic.requirements.find(item => item.skillId === java.skillId)).toMatchObject({
    currentLevel: 'Basic', source: 'SELF_REPORTED', needsTraining: true,
  });
  await expect(javaGap).toContainText('Basic (self-reported)');
  await expect(javaGap).toContainText('Skill gap');

  const ungraded = await data(await request.put(career + '/me', { headers: trainee, data: {
    revision: basic.revision, desiredJobTitle: aliases.java, skills: [{ name: 'Core Java' }],
  } }));
  expect(ungraded.requirements.find(item => item.skillId === java.skillId)).toMatchObject({
    currentLevel: 'Advanced', source: 'ASSESSMENT', needsTraining: false,
  });
  const keywordOnly = await data(await request.put(career + '/me', { headers: trainee, data: {
    revision: ungraded.revision, desiredJobTitle: 'javvaa', skills: [],
  } }));
  expect(keywordOnly.desiredRoleId).toBe(own.desiredRoleId);
  expect(keywordOnly.requirements.find(item => item.skillId === java.skillId)).toMatchObject({
    currentLevel: 'Advanced', source: 'ASSESSMENT', needsTraining: false,
  });
  const python = await data(await request.put(career + '/me', { headers: await login(request, run, 'trainee'), data: {
    revision: keywordOnly.revision, desiredJobTitle: aliases.python, skills: [{ name: 'Flask', levelId: level('Advanced') }],
  } }));
  expect(python.requirements.find(item => item.skill === 'Django/FastAPI/Flask')).toMatchObject({ needsTraining: false, currentLevel: 'Advanced' });
  expect(python.requirements.find(item => item.skill === 'Python')).toMatchObject({ needsTraining: true });
});

test('employer can use defaults, customise them, and publish requirements that feed scoped training planning', async ({
  page, request, smoke, catalogRun: run,
}) => {
  await smoke.signIn('employer', '/employer/skills-catalog', run);
  const editor = page.getByRole('region', { name: 'Job role profiles' });
  await editor.getByLabel('Search job role').fill(aliases.java);
  const roleOption = editor.getByLabel('Job role', { exact: true }).locator('option').filter({ hasText: /^java developer$/i });
  const roleId = Number(await roleOption.getAttribute('value'));
  await editor.getByLabel('Job role', { exact: true }).selectOption(String(roleId));
  await editor.getByRole('button', { name: 'Use catalog skill defaults' }).click();
  const chosenSkills = editor.getByRole('list', { name: 'Selected skills' });
  await expect(chosenSkills).toContainText('Spring Boot');
  await expect(chosenSkills).not.toContainText('Java internals');
  const profilePath = `${employer}/role-profiles/${roleId}`;
  const employerHeaders = await login(request, run, 'employer');
  const defaults = await data(await request.get(profilePath, { headers: employerHeaders }));
  expect(defaults.skills).toEqual([]);
  const java = defaults.catalogSkills.find(item => item.label.toLowerCase() === 'java');
  await data(await request.put(profilePath, { headers: employerHeaders, data: { skills: [java] } }));
  const refs = await data(await request.get(employer + '/reference-data', { headers: employerHeaders }));
  const created = await data(await request.post(employer + '/job-postings', { headers: employerHeaders, data: {
    title: run.id + ' career skills vacancy', description: 'Work on Core Java services.', jobRoleId: roleId,
    educationLevelId: refs.educationLevels[0].id, districtId: run.district, engagementTypeId: refs.engagementTypes[0].id,
    vacancies: 3, minimumPay: 18000, maximumPay: 22000, payFrequencyId: refs.payFrequencies[0].id, skills: [java],
    rounds: [{ name: 'Interview', description: 'Review Java development experience.' }],
  } }), 201);
  expect(created.skills.map(skill => skill.id)).toEqual([java.skillId]);

  const trainee = await login(request, run, 'trainee');
  await data(await request.put(career + '/me', { headers: trainee, data: { revision: 0, desiredJobTitle: aliases.java, skills: [] } }));
  const officer = await login(request, run, 'district');
  const row = async headers => (await data(await request.get(report, { headers }))).trainingPriorities
    .find(item => item.skillId === java.skillId && item.districtId === run.district);
  expect(await row(officer)).toMatchObject({ traineesWithGap: 1, openings: 3, postings: 1, upcomingBatches: 0 });

  async function approveTraining(suffix, description) {
    const future = new Intl.DateTimeFormat('sv-SE', { timeZone: 'Asia/Kolkata' }).format(new Date(Date.now() + 8 * 86_400_000));
    const provider = await login(request, run, 'provider');
    const booking = await data(await request.post(bookings, { headers: provider, data: {
      batchCode: `${run.id}-venue-${suffix}`, seats: 4,
      temporaryVenue: { name: `${suffix} workshop`, address: 'Fixture training site', stateId: run.state, districtId: run.district,
        capacity: 6, permissionToUse: 'Fixture authorization' },
      skillsToTeach: `${run.id} ${description}`,
      sessions: [{ startsAt: future + 'T10:00', endsAt: future + 'T13:00' }],
    } }), 201);
    const admin = await login(request, run, 'admin');
    const reviewed = await data(await request.post(`${bookings}/${booking.booking.id}/review`, { headers: admin, data: { approved: true } }));
    return reviewed.booking.batchId;
  }

  const scriptBatch = await approveTraining('script', 'Java Script foundations');
  expect((await row(await login(request, run, 'district'))).upcomingBatches).toBe(0);
  const javaBatch = await approveTraining('java', 'Core Java services');
  const recommendations = await data(await request.get(career + '/me/training', { headers: await login(request, run, 'trainee') }));
  expect(recommendations.find(item => item.batchId === javaBatch)?.matchedSkills.map(skill => skill.toLowerCase())).toContain('java');
  expect(recommendations.some(item => item.batchId === scriptBatch)).toBe(false);
  expect(sql(`SELECT COUNT(*) FROM training_enrollments WHERE batch_id=${javaBatch};`)).toBe('0');

  const district = await login(request, run, 'district');
  expect((await row(district)).upcomingBatches).toBe(1);
  const outsideDistrict = sql(`SELECT MIN(district_id) FROM districts WHERE state_id=${run.state} AND district_id<>${run.district};`);
  expect((await request.get(report, { headers: district, params: { districtId: outsideDistrict } })).status()).toBe(403);
  const file = await request.get(exportPath + '/csv', { headers: district });
  expect(file.status()).toBe(200);
  expect(await file.text()).toContain('District training priorities,' + java.label);

  await page.getByRole('button', { name: 'Sign Out' }).click();
  await smoke.signIn('district', '/analytics/specialized', run);
  const priorities = page.getByRole('table', { name: 'District training priorities' });
  await expect(priorities.getByRole('row').filter({ hasText: 'Review upcoming batches' })).toContainText(java.label);
});
