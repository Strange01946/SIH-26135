import { randomBytes } from 'node:crypto';
import { expect, test as browserTest } from './support/browser.mjs';
import { quote, sql } from './support/database.mjs';
import { cleanFixtures, seedFixtures } from './support/fixtures.mjs';

const test = browserTest.extend({
  appointmentFixtures: async ({}, use) => {
    const id = 'p314_' + randomBytes(5).toString('hex');
    const prefix = id + '-appointment-';
    try {
      await use(seedFixtures(id));
    } finally {
      sql(`
        DELETE l FROM audit_logs l JOIN users u ON l.actor_user_id=u.user_id
          WHERE LEFT(u.username,LENGTH('${prefix}'))='${prefix}';
        DELETE l FROM system_event_logs l JOIN users u ON l.actor_user_id=u.user_id
          WHERE LEFT(u.username,LENGTH('${prefix}'))='${prefix}';
        DELETE FROM users WHERE LEFT(username,LENGTH('${prefix}'))='${prefix}';
        DELETE FROM districts WHERE district_name='${prefix}district';
        DELETE FROM states WHERE state_name='${prefix}state';
      `);
      cleanFixtures(id);
    }
  },
});
const api = '/api/v1/admin/users';
const officerPath = api + '/provision-government-admin';
const assessorPath = api + '/provision-assessor';
const headersFor = token => ({ Authorization: 'Bearer ' + token });

async function result(response, status) {
  expect(response.status(), response.url() + ' ' + await response.text()).toBe(status);
  return (await response.json()).data;
}

async function login(request, username, password) {
  return headersFor((await result(await request.post('/api/v1/auth/login', {
    data: { usernameOrEmail: username, password },
  }), 200)).accessToken);
}

test('admin provisioning honors role, location, office occupancy and replacement', async ({
  page, request, smoke, appointmentFixtures: run,
}) => {
  const prefix = run.id + '-appointment-';
  const [state, district, foreignState, foreignDistrict, superRole, stateRole, traineeAccount] = sql(`
    START TRANSACTION;
    INSERT INTO states(state_code,state_name,lifecycle_status_id)
    SELECT c.code,'${prefix}state',1 FROM (SELECT 'XZ' code UNION ALL SELECT 'ZX' UNION ALL SELECT 'QZ') c
    WHERE NOT EXISTS(SELECT 1 FROM states s WHERE s.state_code=c.code) LIMIT 1;
    SET @state=LAST_INSERT_ID();
    INSERT INTO districts(state_id,district_code,district_name,lifecycle_status_id)
    VALUES (@state,'D${run.id.slice(5)}','${prefix}district',1);
    SET @district=LAST_INSERT_ID();
    COMMIT;
    SELECT @state,@district,${run.state},${run.district},
      (SELECT role_id FROM roles WHERE role_code='super_admin'),
      (SELECT role_id FROM roles WHERE role_code='state_admin'),
      (SELECT user_id FROM trainees WHERE trainee_id=${run.trainee});
  `).split('\t').map(Number);
  const credentials = name => ({ username: prefix + name, email: prefix + name + '@example.invalid', password: run.password });
  const postOfficer = (headers, name, roleCode, stateId, districtId) => request.post(officerPath, {
    headers, data: { ...credentials(name), roleCode, stateId, districtId },
  });
  const postAssessor = (headers, name, stateId, districtId) => request.post(assessorPath, {
    headers, data: { ...credentials(name), stateId, districtId },
  });
  const open = async () => {
    await page.getByRole('button', { name: /Provision Privileged User/ }).click();
    return page.getByRole('dialog', { name: 'Provision Privileged User Account' });
  };
  const fill = async (modal, name) => {
    const account = credentials(name);
    await modal.getByLabel('Username').fill(account.username);
    await modal.getByLabel('Email address').fill(account.email);
    await modal.getByLabel('Password').fill(account.password);
  };
  const signOut = () => page.getByRole('button', { name: 'Sign Out' }).click();

  const root = headersFor((await smoke.signIn('admin', '/admin/users', run)).accessToken);
  const superForm = await open();
  await expect(superForm.getByLabel('Role Classification').locator('option')).toHaveText(['District Officer', 'State Admin', 'Assessor']);
  await superForm.getByLabel('Role Classification').selectOption('state_admin');
  await expect(superForm.getByLabel('District', { exact: false })).toHaveCount(0);
  await superForm.getByLabel('State or union territory').selectOption(String(state));
  await fill(superForm, 'state-admin');
  const [stateCreated] = await Promise.all([
    smoke.waitApi('POST', officerPath), superForm.getByRole('button', { name: 'Create State Admin' }).click(),
  ]);
  const stateUser = await result(stateCreated, 201);
  await expect(page.getByText(`State Admin “${stateUser.username}” created.`, { exact: true })).toBeVisible();
  const duplicateState = await postOfficer(root, 'state-duplicate', 'state_admin', state);
  expect(duplicateState.status()).toBe(409);
  expect((await duplicateState.json()).code).toBe('OFFICE_ALREADY_ASSIGNED');
  expect((await postOfficer(root, 'legacy-role', 'analyst', state)).status()).toBe(400);
  expect((await postOfficer(root, 'unassigned-officer', 'district_officer', state)).status()).toBe(400);
  expect((await request.post(api + '/provision-super-admin', { headers: root, data: credentials('root-duplicate') })).status()).toBe(404);
  for (const roleId of [superRole, stateRole]) {
    expect((await request.post('/api/v1/users/' + traineeAccount + '/roles', { headers: root, data: { roleId } })).status()).toBe(403);
  }

  const superAssessorForm = await open();
  await superAssessorForm.getByLabel('Role Classification').selectOption('assessor');
  await superAssessorForm.getByLabel('State or union territory').selectOption(String(foreignState));
  await superAssessorForm.getByLabel('District').selectOption(String(foreignDistrict));
  await fill(superAssessorForm, 'root-assessor');
  const [rootAssessorCreated] = await Promise.all([
    smoke.waitApi('POST', assessorPath), superAssessorForm.getByRole('button', { name: 'Create Assessor' }).click(),
  ]);
  const rootAssessor = await result(rootAssessorCreated, 201);
  expect(rootAssessor).toMatchObject({ stateId: foreignState, districtId: foreignDistrict, createdByUserId: stateUser.createdByUserId });
  await expect(page.getByText(`Assessor “${rootAssessor.username}” created.`, { exact: true })).toBeVisible();
  await signOut();
  const rootAssessorAccounts = { ...run, users: { ...run.users, assessor: rootAssessor.username } };
  const signedInAssessor = await smoke.signIn('assessor', '/assessor/dashboard', rootAssessorAccounts);
  expect(signedInAssessor.authorities).toContain('ROLE_assessor');
  await expect(page.getByRole('heading', { name: 'Assessor Workbench' })).toBeVisible();
  expect((await postAssessor(headersFor(signedInAssessor.accessToken), 'assessor-created-by-assessor', state, district)).status()).toBe(403);

  await signOut();
  const scopedAccounts = { ...run, users: { ...run.users, stateadmin: stateUser.username } };
  const stateHeaders = headersFor((await smoke.signIn('stateadmin', '/admin/dashboard', scopedAccounts)).accessToken);
  await page.getByRole('link', { name: 'User Provisioning', exact: true }).first().click();
  const stateForm = await open();
  await expect(stateForm.getByLabel('Role Classification').locator('option')).toHaveText(['District Officer', 'Assessor']);
  await expect(stateForm.getByLabel('State or union territory')).toBeDisabled();
  await expect(stateForm.getByLabel('State or union territory')).toHaveValue(String(state));
  expect((await postOfficer(stateHeaders, 'outside-officer', 'district_officer', foreignState, foreignDistrict)).status()).toBe(403);
  expect((await postOfficer(stateHeaders, 'forged-district', 'district_officer', state, foreignDistrict)).status()).toBe(400);
  expect((await postOfficer(stateHeaders, 'scoped-state-admin', 'state_admin', foreignState)).status()).toBe(403);
  await stateForm.getByLabel('Role Classification').selectOption('assessor');
  await expect(stateForm.getByLabel('State or union territory')).toBeEnabled();
  await stateForm.getByLabel('State or union territory').selectOption(String(foreignState));
  await stateForm.getByLabel('District').selectOption(String(foreignDistrict));
  await fill(stateForm, 'state-assessor');
  const [assessorCreated] = await Promise.all([
    smoke.waitApi('POST', assessorPath), stateForm.getByRole('button', { name: 'Create Assessor' }).click(),
  ]);
  expect(await result(assessorCreated, 201)).toMatchObject({ stateId: foreignState, districtId: foreignDistrict, createdByUserId: stateUser.id });
  await expect(page.getByRole('rowheader', { name: prefix + 'state-assessor' })).toBeVisible();
  await expect(page.getByRole('rowheader', { name: run.users.admin, exact: true })).toHaveCount(0);

  const admin = await login(request, run.users.admin, run.password);
  const race = await Promise.all([
    postOfficer(stateHeaders, 'district-a', 'district_officer', state, district),
    postOfficer(admin, 'district-b', 'district_officer', state, district),
  ]);
  expect(race.map(response => response.status()).sort()).toEqual([201, 409]);
  const incumbent = await result(race.find(response => response.status() === 201), 201);
  expect((await race.find(response => response.status() === 409).json()).code).toBe('OFFICE_ALREADY_ASSIGNED');
  expect(sql(`SELECT COUNT(*) FROM users u JOIN user_roles ur USING (user_id) JOIN roles r USING (role_id)
    WHERE u.district_id=${district} AND u.user_status_id=2 AND r.role_code='district_officer';`)).toBe('1');

  await signOut();
  const officerAccounts = { ...run, users: { ...run.users, district: incumbent.username } };
  const districtHeaders = headersFor((await smoke.signIn('district', '/admin/users', officerAccounts)).accessToken);
  const districtForm = await open();
  await expect(districtForm.getByLabel('Role Classification').locator('option')).toHaveText(['Assessor']);
  await expect(districtForm.getByLabel('State or union territory')).toBeEnabled();
  expect((await postOfficer(districtHeaders, 'district-elevation', 'district_officer', state, district)).status()).toBe(403);
  await districtForm.getByLabel('State or union territory').selectOption(String(foreignState));
  await districtForm.getByLabel('District').selectOption(String(foreignDistrict));
  await fill(districtForm, 'district-assessor');
  const [districtAssessor] = await Promise.all([
    smoke.waitApi('POST', assessorPath), districtForm.getByRole('button', { name: 'Create Assessor' }).click(),
  ]);
  const assessor = await result(districtAssessor, 201);
  expect(assessor).toMatchObject({ stateId: foreignState, districtId: foreignDistrict, createdByUserId: incumbent.id });
  const assessorHeaders = await login(request, assessor.username, run.password);
  expect((await request.get('/api/v1/assessor/open-batch-assessments', { headers: assessorHeaders })).status()).toBe(200);

  const replacementAdmin = await login(request, run.users.admin, run.password);
  sql(`UPDATE users SET user_status_id=3 WHERE user_id=${incumbent.id} AND username=${quote(incumbent.username)};`);
  expect((await postOfficer(replacementAdmin, 'locked-duplicate', 'district_officer', state, district)).status()).toBe(409);
  const update = userStatusId => request.put('/api/v1/users/' + incumbent.id, { headers: replacementAdmin, data: { userStatusId } });
  await result(await update(4), 200);
  await result(await postOfficer(replacementAdmin, 'replacement', 'district_officer', state, district), 201);
  expect((await update(2)).status()).toBe(409);
});
