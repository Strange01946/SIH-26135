import { randomBytes } from 'node:crypto';
import { expect, test } from './support/browser.mjs';
import { quote, sql } from './support/database.mjs';
import { cleanFixtures, seedFixtures } from './support/fixtures.mjs';

const career = '/api/v1/career-progress';
const auth = session => ({ Authorization: `Bearer ${session.accessToken}` });

test('career directory paginates and filters before applying the admin’s resident jurisdiction', async ({ page, request, smoke }) => {
  const run = smoke.run;
  const prefix = `${run.id}-dir-`;
  const locations = sql(`SELECT state_id,district_id FROM districts WHERE state_id=${run.state} AND district_id<>${run.district}
    AND deleted_at IS NULL AND lifecycle_status_id=1 ORDER BY district_id LIMIT 1;
    SELECT state_id,district_id FROM districts WHERE state_id<>${run.state} AND deleted_at IS NULL
    AND lifecycle_status_id=1 ORDER BY district_id LIMIT 1;`).split('\n').map(row => row.split('\t').map(Number));
  expect(locations).toHaveLength(2);
  const [[, siblingDistrict], [otherState, otherDistrict]] = locations;
  const local = Array.from({ length: 12 }, (_, index) => `${prefix}${String(index + 1).padStart(2, '0')}`);
  const sibling = `${prefix}sibling`;
  const outsider = `${prefix}outside`;
  const removed = `${prefix}removed`;
  const rows = [...local.map(code => [code, run.state, run.district]), [sibling, run.state, siblingDistrict],
    [outsider, otherState, otherDistrict], [removed, run.state, run.district]];

  try {
    sql(`INSERT INTO trainees(registration_number,first_name,middle_name,last_name,gender_id,state_id,district_id,
      current_employment_status_id,profile_status_id,deleted_at) VALUES ${rows.map(([code, state, district]) =>
      `(${quote(code)},'Directory','Test','Learner',1,${state},${district},1,3,${code === removed ? 'NOW()' : 'NULL'})`).join(',')};`);
    const otherTrainee = Number(sql(`SELECT trainee_id FROM trainees WHERE registration_number=${quote(outsider)};`));
    const siblingTrainee = Number(sql(`SELECT trainee_id FROM trainees WHERE registration_number=${quote(sibling)};`));
    const employmentId = Number(sql(`SELECT employment_id FROM employment_records WHERE trainee_id=${run.trainee};`));
    const table = page.getByRole('table', { name: 'Trainee directory' });
    const stateFilter = page.getByLabel('State or union territory');
    const districtFilter = page.getByLabel('District', { exact: true });
    const pager = page.getByRole('navigation', { name: 'Trainee directory pages' });
    const search = async term => {
      await page.getByLabel('Candidate name or registration number').fill(term);
      await page.getByRole('button', { name: 'Search candidates' }).click();
    };
    const entries = () => table.locator('tbody tr');
    const codes = () => entries().locator('td:nth-child(2)').allTextContents();
    const signOut = () => page.getByRole('button', { name: 'Sign Out' }).click();

    const nationwide = auth(await smoke.signIn('admin', '/admin/careers'));
    await expect(entries()).toHaveCount(10);
    await expect(pager).toContainText('Showing 1–10 of');
    await search(prefix);
    await expect(pager).toContainText('Showing 1–10 of 14 trainees');
    await pager.getByRole('button', { name: 'Next' }).click();
    await expect(entries()).toHaveCount(4);
    await expect(pager).toContainText('Page 2 of 2');
    await expect(table.getByText(outsider, { exact: true })).toBeVisible();
    await expect(table.getByText(removed, { exact: true })).toHaveCount(0);
    await stateFilter.selectOption(String(run.state));
    await expect(pager).toContainText('Showing 1–10 of 13 trainees');
    await districtFilter.selectOption(String(run.district));
    await expect(pager).toContainText('Showing 1–10 of 12 trainees');
    expect(await codes()).toEqual(local.slice(0, 10));
    await pager.getByRole('button', { name: 'Next' }).click();
    await expect(pager).toContainText('Showing 11–12 of 12 trainees');
    expect(await codes()).toEqual(local.slice(10));
    await pager.getByRole('button', { name: 'Previous' }).click();
    await expect(pager).toContainText('Page 1 of 2');
    await search('Directory Test Learner');
    await expect(pager).toContainText('Showing 1–10 of 12 trainees');
    await search(run.candidateCode);
    const ownRow = entries().filter({ hasText: run.candidateCode });
    const detail = await request.get(`${career}/candidates/${run.trainee}`, { headers: nationwide });
    expect(detail.status()).toBe(200);
    const { candidate } = (await detail.json()).data;
    await expect(ownRow.getByRole('cell', { name: candidate.status, exact: true })).toBeVisible();
    await ownRow.getByRole('button').press('Enter');
    await expect(page.getByRole('region', { name: 'Candidate career record' })).toContainText(run.candidateCode);
    const employment = page.getByRole('region', { name: 'Employment and retention' });
    await expect(employment).toContainText('Smoke Solar Services');
    await expect(employment.getByRole('button', { name: 'Record employment exit' })).toHaveCount(0);
    const today = new Intl.DateTimeFormat('sv-SE', { timeZone: 'Asia/Kolkata' }).format(new Date());
    const retiredExit = await request.post(`/api/v1/employments/${employmentId}/exit`, {
      headers: nationwide, data: { separationDate: today, exitType: 'VOLUNTARY', confirmUnemployment: false },
    });
    expect(retiredExit.status()).toBe(403);
    expect(sql(`SELECT end_date IS NULL FROM employment_records WHERE employment_id=${employmentId};`)).toBe('1');

    await signOut();
    const stateAdmin = auth(await smoke.signIn('stateadmin', '/admin/careers'));
    await expect(page.getByRole('link', { name: 'Career Progression' })).toBeVisible();
    await expect(stateFilter).toBeDisabled();
    await expect(stateFilter).toHaveValue(String(run.state));
    await expect(districtFilter).toBeEnabled();
    await search(prefix);
    await expect(pager).toContainText('Showing 1–10 of 13 trainees');
    await districtFilter.selectOption(String(siblingDistrict));
    await expect(table.getByText(sibling, { exact: true })).toBeVisible();
    expect((await request.get(`${career}/directory`, { headers: stateAdmin, params: { districtId: otherDistrict } })).status()).toBe(403);
    expect((await request.get(`${career}/candidates/${otherTrainee}`, { headers: stateAdmin })).status()).toBe(403);

    await signOut();
    const districtOfficer = auth(await smoke.signIn('district', '/admin/careers'));
    await expect(districtFilter).toBeDisabled();
    await expect(districtFilter).toHaveValue(String(run.district));
    await search(prefix);
    await expect(pager).toContainText('Showing 1–10 of 12 trainees');
    await search(sibling);
    await expect(page.getByText('No trainees match the selected filters.')).toBeVisible();
    await search(run.candidateCode);
    await entries().filter({ hasText: run.candidateCode }).getByRole('cell', { name: run.candidateCode }).click();
    await expect(page.getByRole('region', { name: 'Employment and retention' })).toContainText('Smoke Solar Services');
    await expect(page.getByRole('region', { name: 'Candidate skills and job goal' })).toBeVisible();
    await expect(page.getByRole('button', { name: 'Record employment exit' })).toHaveCount(0);
    expect((await request.get(`${career}/directory`, { headers: districtOfficer, params: { districtId: siblingDistrict } })).status()).toBe(403);
    expect((await request.get(`${career}/candidates/${siblingTrainee}`, { headers: districtOfficer })).status()).toBe(403);
    expect((await request.get(`/api/v1/career-skills/trainees/${siblingTrainee}`, { headers: districtOfficer })).status()).toBe(403);
    expect((await request.get(`/api/v1/employments/${employmentId}/retention`, { headers: districtOfficer })).status()).toBe(200);
    expect((await request.post(`/api/v1/employments/${employmentId}/exit`, { headers: districtOfficer, data: {} })).status()).toBe(403);
    await signOut();
    const trainee = auth(await smoke.signIn('trainee', '/trainee/profile'));
    expect((await request.get(`${career}/directory`, { headers: trainee })).status()).toBe(403);
  } finally {
    sql(`DELETE FROM trainees WHERE registration_number IN (${rows.map(([code]) => quote(code)).join(',')});`);
  }
});

test('admins can confirm unemployment for an exit already in career history', async ({ page, smoke }) => {
  const id = 'p314_' + randomBytes(5).toString('hex');
  try {
    const run = seedFixtures(id);
    const employmentId = Number(sql(`SELECT employment_id FROM employment_records WHERE trainee_id=${run.trainee};`));
    sql(`START TRANSACTION;
      UPDATE employment_records SET end_date=CURDATE()-INTERVAL 1 DAY,is_current=0,
        employment_spell_status_id=(SELECT employment_spell_status_id FROM ref_employment_spell_status WHERE status_code='ENDED')
        WHERE employment_id=${employmentId};
      INSERT INTO employment_exit_events(employment_id,trainee_id,enrollment_id,separation_date,
        employment_exit_reason_id,separation_nature_id,employment_info_source_id,record_verification_status_id)
      SELECT employment_id,trainee_id,enrollment_id,end_date,
        (SELECT employment_exit_reason_id FROM ref_employment_exit_reason WHERE reason_code='CONTRACT_END'),
        (SELECT separation_nature_id FROM ref_separation_nature WHERE nature_code='CONTRACT_END'),
        employment_info_source_id,record_verification_status_id
      FROM employment_records WHERE employment_id=${employmentId};
      COMMIT;`);
    await smoke.signIn('admin', '/admin/careers', run);
    await page.getByLabel('Candidate name or registration number').fill(run.candidateCode);
    await page.getByRole('button', { name: 'Search candidates' }).click();
    await page.getByRole('button', { name: new RegExp(run.candidateCode) }).click();
    const history = page.getByRole('region', { name: 'Employment and retention' });
    await expect(history).toContainText('End of contract / apprenticeship');
    await history.getByRole('button', { name: 'Confirm unemployment' }).click();
    const dialog = page.getByRole('dialog', { name: 'Confirm unemployment' });
    await dialog.getByRole('combobox', { name: 'Unemployment reason', exact: true }).selectOption({ index: 1 });
    await expect(dialog.getByLabel('Separation date')).toHaveCount(0);
    await dialog.getByRole('button', { name: 'Start unemployment period' }).click();
    await expect(page.getByText('Unemployment confirmed for the recorded exit.')).toBeVisible();
    expect(sql(`SELECT COUNT(*) FROM trainee_unemployment_events WHERE preceding_employment_id=${employmentId};`)).toBe('1');
    expect(sql(`SELECT COUNT(*) FROM employment_exit_events WHERE employment_id=${employmentId};`)).toBe('1');
  } finally {
    cleanFixtures(id);
  }
});
