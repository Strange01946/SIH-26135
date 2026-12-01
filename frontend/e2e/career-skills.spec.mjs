import { randomBytes } from 'node:crypto';
import { expect, test as liveTest } from './support/browser.mjs';
import { sql } from './support/database.mjs';
import { cleanFixtures, seedFixtures } from './support/fixtures.mjs';

const career = '/api/v1/career-skills';
const catalog = '/api/v1/employer/skills-catalog';
const report = '/api/v1/dashboards/specialized/outcomes';
const bookings = '/api/v1/venue-bookings';
const day = offset => new Intl.DateTimeFormat('sv-SE', { timeZone: 'Asia/Kolkata' })
  .format(new Date(Date.now() + offset * 86_400_000));
const auth = token => ({ Authorization: `Bearer ${token}` });

async function result(response, status) {
  const payload = await response.json();
  expect(response.status(), payload.message).toBe(status);
  return payload.data;
}

async function login(request, run, role) {
  const response = await request.post('/api/v1/auth/login', { data: { usernameOrEmail: run.users[role], password: run.password } });
  return auth((await result(response, 200)).accessToken);
}

const signOut = page => page.getByRole('button', { name: 'Sign Out' }).click();

const test = liveTest.extend({
  careerFixtures: async ({}, use) => {
    const id = 'p314_' + randomBytes(5).toString('hex');
    try {
      await use(seedFixtures(id));
    } finally {
      cleanFixtures(id);
    }
  },
});

test('trainee skills, employment profiles and training demand connect across roles', async ({ page, request, smoke, careerFixtures: run }) => {
  const skillName = 'Torque diagnostics ' + run.id;
  const safetySkill = 'Workshop safety ' + run.id;
  const typedSkill = 'Torque diagnositcs ' + run.id;
  const typedRole = run.id + ' Torque Technicain';
  await smoke.signIn('employer', '/employer/skills-catalog', run);
  await page.getByText('Add a missing skill, category or job role', { exact: true }).click();
  const create = page.getByRole('button', { name: 'Add catalog entry' });
  await page.getByLabel('Category name').fill(run.id + ' Workshop Skills');
  const [categoryResponse] = await Promise.all([smoke.waitApi('POST', `${catalog}/CATEGORY`), create.click()]);
  const category = await result(categoryResponse, 201);
  await page.getByLabel('Entry type').selectOption('SKILL');
  await page.getByLabel('Skill name', { exact: true }).fill(skillName);
  await page.getByLabel('Skill category', { exact: true }).selectOption(String(category.id));
  const [skillResponse] = await Promise.all([smoke.waitApi('POST', `${catalog}/SKILL`), create.click()]);
  const { id: skillId } = await result(skillResponse, 201);
  await page.getByLabel('Skill name', { exact: true }).fill(safetySkill);
  const [safetyResponse] = await Promise.all([smoke.waitApi('POST', `${catalog}/SKILL`), create.click()]);
  const { id: safetyId } = await result(safetyResponse, 201);
  await page.getByLabel('Entry type').selectOption('ROLE');
  await page.getByLabel('Job role name').fill(run.id + ' Torque Technician');
  await page.getByLabel('Sector', { exact: true }).selectOption({ index: 1 });
  const sectorId = Number(await page.getByLabel('Sector', { exact: true }).inputValue());
  const [roleResponse] = await Promise.all([smoke.waitApi('POST', `${catalog}/ROLE`), create.click()]);
  const { id: roleId } = await result(roleResponse, 201);
  const roleProfile = '/api/v1/employer/role-profiles/' + roleId;
  const editor = page.getByRole('region', { name: 'Job role profiles' });
  await editor.getByLabel('Job role', { exact: true }).selectOption(String(roleId));
  async function addSkill(label, id, level) {
    await editor.getByLabel('Search skills by name or code').fill(label);
    await editor.getByLabel('Skill', { exact: true }).selectOption(String(id));
    await editor.getByLabel('Skill level', { exact: true }).selectOption({ label: level });
    await editor.getByRole('button', { name: 'Add skill', exact: true }).click();
  }
  await addSkill(skillName, skillId, 'Basic');
  await addSkill(safetySkill, safetyId, 'Intermediate');
  const [profileResponse] = await Promise.all([smoke.waitApi('PUT', roleProfile),
    editor.getByRole('button', { name: 'Save role profile' }).click()]);
  const profile = await result(profileResponse, 200);
  expect(profile.skills).toHaveLength(2);
  await expect(editor.getByRole('status')).toHaveText('Role profile saved.');

  const root = await login(request, run, 'admin');
  const filters = { stateId: run.state, districtId: run.district, sectorId };
  expect((await result(await request.get(report, { headers: root, params: filters }), 200)).vacancySkillDemand).toEqual([]);
  expect((await request.post(`${catalog}/ROLE`, { headers: root, data: { name: 'Admin edit', parentId: sectorId } })).status()).toBe(403);
  expect((await request.put(roleProfile, { headers: root, data: { skills: profile.skills } })).status()).toBe(403);

  const secondId = 'p314_' + randomBytes(5).toString('hex');
  try {
    const second = seedFixtures(secondId);
    const other = await login(request, second, 'employer');
    expect((await result(await request.get(roleProfile, { headers: other }), 200)).skills).toEqual([]);
    const reused = await result(await request.post(`${catalog}/ROLE`, { headers: other,
      data: { name: run.id.toUpperCase() + '  Torque Technician', parentId: sectorId } }), 201);
    expect(reused.id).toBe(roleId);
    const otherSkill = { skillId, levelId: profile.skills.find(skill => skill.skillId === safetyId).levelId };
    expect((await result(await request.put(roleProfile, { headers: other, data: { skills: [otherSkill] } }), 200)).skills)
      .toEqual([{ ...otherSkill, label: skillName }]);
    expect((await request.delete(roleProfile, { headers: other })).status()).toBe(204);
  } finally {
    cleanFixtures(secondId);
  }

  const employer = await login(request, run, 'employer');
  expect((await result(await request.get(roleProfile, { headers: employer }), 200)).skills).toEqual(profile.skills);
  await page.getByRole('main').getByRole('link', { name: 'Job vacancies', exact: true }).click();
  await page.getByRole('button', { name: 'New vacancy' }).click();
  const vacancyForm = page.getByRole('dialog', { name: 'Publish a job vacancy' });
  await vacancyForm.getByLabel('Vacancy title').fill(run.id + ' career skills vacancy');
  await vacancyForm.getByLabel('Job role', { exact: true }).selectOption(String(roleId));
  await vacancyForm.getByRole('button', { name: 'Use saved role profile' }).click();
  await expect(vacancyForm.getByRole('list', { name: 'Selected skills' }).getByRole('listitem')).toHaveCount(2);
  await vacancyForm.getByLabel('Engagement type').selectOption({ index: 1 });
  await vacancyForm.getByLabel('Required qualification').selectOption({ index: 1 });
  await vacancyForm.getByLabel('Work district').selectOption(String(run.district));
  await vacancyForm.getByLabel('Number of openings').fill('2');
  await vacancyForm.getByLabel('Pay frequency').selectOption({ index: 1 });
  await vacancyForm.getByLabel('Minimum pay (INR)').fill('12000');
  await vacancyForm.getByLabel('Maximum pay (INR)').fill('20000');
  await vacancyForm.getByLabel('Job description').fill('Diagnose vehicle problems and follow workshop safety procedures.');
  await vacancyForm.getByLabel('Round 1 name').fill('Interview');
  await vacancyForm.getByLabel('Round 1 description').fill('Review the candidate’s workshop experience.');
  const [vacancyResponse] = await Promise.all([smoke.waitApi('POST', '/api/v1/employer/job-postings'),
    vacancyForm.getByRole('button', { name: 'Publish vacancy', exact: true }).click()]);
  const vacancy = await result(vacancyResponse, 201);
  expect(vacancy.skills.map(skill => skill.id).sort()).toEqual([skillId, safetyId].sort());
  const changedProfile = { skills: [{ skillId, levelId: profile.skills.find(skill => skill.skillId === safetyId).levelId }] };
  await result(await request.put(roleProfile, { headers: employer, data: changedProfile }), 200);
  const skillMatches = await result(await request.get('/api/v1/employer/skills', {
    headers: employer, params: { search: typedSkill },
  }), 200);
  expect(skillMatches[0]).toMatchObject({ id: skillId });
  const vacancies = await result(await request.get('/api/v1/employer/job-postings', {
    headers: employer, params: { search: 'torque technicain' },
  }), 200);
  expect(vacancies.content[0]).toMatchObject({ id: vacancy.id, skills: vacancy.skills });
  await signOut(page);

  const provider = await login(request, run, 'provider');
  const booking = await result(await request.post(bookings, { headers: provider, data: {
    batchCode: run.id + '-venue-career', seats: 8,
    temporaryVenue: { name: 'Career skills workshop', address: 'Fixture training site', stateId: run.state,
      districtId: run.district, capacity: 12, permissionToUse: 'Local fixture authorization' },
    skillsToTeach: run.id + ' hands-on torque diagnostics and workshop safety',
    sessions: [{ startsAt: day(8) + 'T10:00', endsAt: day(8) + 'T13:00' }],
  } }), 201);
  const reviewer = await login(request, run, 'admin');
  const approved = await result(await request.post(`${bookings}/${booking.booking.id}/review`, {
    headers: reviewer, data: { approved: true },
  }), 200);
  const batchId = approved.booking.batchId;
  expect(batchId).toBeGreaterThan(0);
  const officer = await login(request, run, 'district');
  const demand = (await result(await request.get(report, { headers: officer, params: filters }), 200)).vacancySkillDemand;
  expect(demand).toHaveLength(2);
  for (const row of demand) {
    expect(row).toMatchObject({ roleId, districtId: run.district, postings: 1, openings: 2, upcomingBatches: 1 });
  }
  const exported = await request.get('/api/v1/analytics/export/specialized-outcomes/json', { headers: officer, params: filters });
  expect(exported.status()).toBe(200);
  expect((await exported.json()).vacancySkillDemand).toEqual(demand);
  const csv = await request.get('/api/v1/analytics/export/specialized-outcomes/csv', { headers: officer, params: filters });
  expect(csv.status()).toBe(200);
  expect(await csv.text()).toContain('Employer skill demand,' + safetySkill);
  const earlier = await result(await request.get(report, { headers: officer, params: { ...filters, fiscalYear: 'FY2000-01' } }), 200);
  expect(earlier.vacancySkillDemand).toEqual([]);

  const trainee = await smoke.signIn('trainee', '/trainee/profile', run);
  const own = page.getByRole('region', { name: 'My skills and job goal' });
  await own.getByLabel('Search desired job role', { exact: true }).fill(typedRole);
  await expect(own.getByLabel('Desired job role', { exact: true }).locator(`option[value="${roleId}"]`)).toHaveCount(1);
  await own.getByLabel('Desired job title', { exact: true }).fill(typedRole);
  await own.getByRole('button', { name: 'Add a skill' }).click();
  await own.getByLabel('Skill name 1').fill(typedSkill);
  await own.getByLabel('Skill level 1').selectOption({ label: 'Basic' });
  await own.getByRole('button', { name: 'Add a skill' }).click();
  await own.getByLabel('Skill name 2').fill('Workshop planning');
  const [saved] = await Promise.all([smoke.waitApi('PUT', career + '/me'),
    own.getByRole('button', { name: 'Save skills and job goal' }).click()]);
  const savedProfile = await result(saved, 200);
  expect(savedProfile).toMatchObject({ revision: 1, desiredRoleId: roleId, desiredJobTitle: typedRole });
  expect(savedProfile.skills).toEqual(expect.arrayContaining([expect.objectContaining({ name: 'Workshop planning' }),
    expect.objectContaining({ name: typedSkill, skillId, level: 'Basic' })]));
  expect(savedProfile.requirements).toEqual(expect.arrayContaining([
    expect.objectContaining({ skillId, requiredLevel: 'Basic', needsTraining: false }),
    expect.objectContaining({ skillId: safetyId, requiredLevel: 'Intermediate', needsTraining: true }),
  ]));
  const referenced = await result(await request.get(career + '/me', { headers: auth(trainee.accessToken) }), 200);
  expect(referenced.desiredRoleId).toBe(roleId);
  expect(referenced.requirements).toEqual(expect.arrayContaining([
    expect.objectContaining({ skillId, currentLevel: 'Basic', needsTraining: false }),
  ]));
  const activeFollowup = await request.get('/api/v1/trainees/me/followup-surveys', { headers: auth(trainee.accessToken) });
  expect((await result(activeFollowup, 200)).followupConsentGranted).toBe(false);
  await expect(own.getByRole('status')).toHaveText('Skills and job goal saved.');
  const stale = await request.put(career + '/me', { headers: auth(trainee.accessToken),
    data: { revision: 0, skills: [{ name: 'Outdated edit' }] } });
  expect(stale.status()).toBe(409);
  await signOut(page);

  const admin = auth((await smoke.signIn('admin', '/admin/careers', run)).accessToken);
  await expect(page.getByText('Select a candidate to open their career record.')).toBeVisible();
  await expect(page.getByText('Skills and job role catalog', { exact: true })).toHaveCount(0);

  await page.getByLabel('Candidate name or registration number').fill(run.candidateCode);
  await page.getByRole('button', { name: 'Search candidates' }).click();
  await page.getByRole('button', { name: new RegExp(run.candidateCode) }).click();
  const staff = page.getByRole('region', { name: 'Candidate skills and job goal' });
  await expect(staff).toContainText('Workshop planning');
  const missingLevel = staff.getByRole('listitem').filter({ hasText: safetySkill });
  await expect(missingLevel).toContainText('Level unknown');
  await expect(staff.getByRole('combobox')).toHaveCount(0);
  await expect(staff.getByRole('button', { name: 'Save role requirement' })).toHaveCount(0);
  for (const path of ['/api/v1/career-progress/recommendations/1/enrollment', '/api/v1/workflows/skill-gap-remediation/enroll-remediation-course']) {
    expect((await request.post(path, { headers: admin, data: {} })).ok()).toBe(false);
  }
  await page.goto('/analytics/specialized?' + new URLSearchParams(filters));
  const mis = page.getByRole('table', { name: 'Employer skill demand and local training' });
  await expect(mis.getByRole('rowheader', { name: skillName })).toBeVisible();
  await expect(mis.getByRole('rowheader', { name: safetySkill })).toBeVisible();
  await signOut(page);

  const assessor = await smoke.signIn('assessor', '/assessor/assessments/' + run.assessment, run);
  const assessmentMatches = await result(await request.get('/api/v1/assessor/assessments', {
    headers: auth(assessor.accessToken), params: { search: 'fixture crourse' },
  }), 200);
  expect(assessmentMatches).toEqual(expect.arrayContaining([expect.objectContaining({ id: run.assessment })]));
  await page.getByText('Candidate skills and job goals', { exact: true }).click();
  await page.getByLabel('Candidate for skill observations').selectOption(String(run.trainee));
  const observations = page.getByRole('region', { name: 'Candidate skill observations' });
  await expect(observations).toContainText('Workshop planning');
  await observations.getByLabel('Skill', { exact: true }).selectOption(String(skillId));
  await observations.getByLabel('Observed skill level').selectOption({ label: 'Awareness' });
  const [observation] = await Promise.all([smoke.waitApi('PUT', `${career}/assessments/${run.assessment}/trainees/${run.trainee}`),
    observations.getByRole('button', { name: 'Save observation' }).click()]);
  expect((await result(observation, 200)).evidence).toEqual(expect.arrayContaining([
    expect.objectContaining({ skillId, level: 'Awareness', source: 'ASSESSMENT' }),
  ]));
  expect((await request.get(`${career}/assessments/${run.assessment}/trainees/${run.prospect}`,
    { headers: auth(assessor.accessToken) })).status()).toBe(404);
  await signOut(page);

  await smoke.signIn('trainee', '/trainee/journey', run);
  const careerSkills = page.getByRole('region', { name: 'My skills and job goal' });
  await expect(careerSkills).toContainText('Basic (self-reported)');
  await expect(careerSkills.getByText(`${skillName} · Awareness`, { exact: true })).toBeVisible();
  const section = page.getByRole('region', { name: 'Upcoming training suggestions' });
  const session = section.getByRole('listitem').filter({ hasText: 'Career skills workshop' });
  await expect(session.getByText('Matches your gaps', { exact: true }).locator('..')).toHaveText(`Matches your gaps · ${safetySkill}`);
  const [interested] = await Promise.all([smoke.waitApi('PUT', `${career}/me/training/${batchId}/interest`),
    session.getByRole('button', { name: 'Mark interested', exact: true }).click()]);
  expect(interested.status()).toBe(204);
  await expect(session.getByRole('button', { name: 'Interested', exact: true })).toBeDisabled();
  await section.getByLabel('Search upcoming training by skill or location').fill('diagnositcs torque');
  await section.getByRole('button', { name: 'Search training' }).click();
  await expect(session).toContainText('Career skills workshop');
  expect(sql(`SELECT COUNT(*) FROM training_enrollments WHERE batch_id=${batchId};`)).toBe('0');
  await signOut(page);

  const ownProvider = await smoke.signIn('provider', '/provider/venue-bookings?booking=' + approved.booking.id, run);
  await expect(page.getByText('Trainees interested', { exact: true }).locator('..')).toHaveText('Trainees interested 1');
  const denied = await request.get(`${career}/trainees/${run.trainee}`, { headers: auth(ownProvider.accessToken) });
  expect(denied.status()).toBe(403);
  const outsider = await login(request, run, 'outsider');
  expect((await request.get(`${career}/provider/batches/${batchId}/interest`, { headers: outsider })).status()).toBe(404);

  await signOut(page);
  await smoke.signIn('trainee', '/trainee/profile', run);
  await expect(own).toContainText('Workshop planning');
  await own.getByLabel('Desired job role', { exact: true }).selectOption('');
  await own.getByLabel('Desired job title').fill('Independent workshop planner');
  const [changed] = await Promise.all([smoke.waitApi('PUT', career + '/me'),
    own.getByRole('button', { name: 'Save skills and job goal' }).click()]);
  expect(await result(changed, 200)).toMatchObject({ revision: 2, desiredJobTitle: 'Independent workshop planner', requirements: [] });
  await own.getByRole('link', { name: 'See upcoming training' }).click();
  await expect(session.getByRole('button', { name: 'Interested', exact: true })).toBeDisabled();
  const [dismissed] = await Promise.all([smoke.waitApi('PUT', `${career}/me/training/${batchId}/interest`),
    session.getByRole('button', { name: 'Mark not interested' }).click()]);
  expect(dismissed.status()).toBe(204);
  await expect(session.getByRole('button', { name: 'Not interested', exact: true })).toBeDisabled();
  const providerAgain = await login(request, run, 'provider');
  expect(await result(await request.get(`${career}/provider/batches/${batchId}/interest`, { headers: providerAgain }), 200)).toEqual({ interested: 0 });
});
