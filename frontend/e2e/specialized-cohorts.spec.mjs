import { randomBytes } from 'node:crypto';
import { readFile } from 'node:fs/promises';
import { expect, test as browserTest } from './support/browser.mjs';
import { quote, sql } from './support/database.mjs';
import { cleanFixtures, seedFixtures } from './support/fixtures.mjs';

const test = browserTest.extend({
  cohortFixtures: async ({}, use) => {
    const id = 'p314_' + randomBytes(5).toString('hex');
    try {
      await use(seedFixtures(id));
    } finally {
      cleanFixtures(id);
    }
  },
});
const dashboard = '/api/v1/dashboards/specialized';
const exportsPath = '/api/v1/analytics/export/specialized-cohorts';
const auth = token => ({ Authorization: 'Bearer ' + token });

async function data(response, status = 200) {
  const body = await response.json();
  expect(response.status(), JSON.stringify(body)).toBe(status);
  return body.data;
}

async function login(request, run, role) {
  return auth((await data(await request.post('/api/v1/auth/login', {
    data: { usernameOrEmail: run.users[role], password: run.password },
  }))).accessToken);
}

test('scoped wages, attendance and assessment warnings agree with CSV and JSON exports', async ({
  page, request, smoke, cohortFixtures: run,
}) => {
  const [job, today, otherState, otherDistrict] = sql(`
    START TRANSACTION;
    SET @completed=(SELECT batch_id FROM training_batches WHERE batch_code='${run.id}-assess-batch');
    SET @provider=(SELECT user_id FROM users WHERE username=${quote(run.users.provider)});
    UPDATE training_batches SET start_date=CURRENT_DATE-INTERVAL 10 MONTH,end_date=CURRENT_DATE-INTERVAL 9 MONTH,
      batch_status_id=(SELECT batch_status_id FROM ref_batch_status WHERE status_code='COMPLETED') WHERE batch_id=@completed;
    UPDATE training_enrollments SET enrollment_status_id=3,enrollment_date=CURRENT_DATE-INTERVAL 10 MONTH,
      start_date=CURRENT_DATE-INTERVAL 10 MONTH WHERE batch_id=@completed;
    SET @enrollment=(SELECT enrollment_id FROM training_enrollments WHERE batch_id=@completed AND trainee_id=${run.trainee});
    SET @job=(SELECT employment_id FROM employment_records WHERE employment_number='${run.id}-employment');
    UPDATE employment_records SET starting_salary=240000,salary_frequency_id=2,employment_info_source_id=3,
      record_verification_status_id=4 WHERE employment_id=@job;
    INSERT INTO employment_records(employment_number,trainee_id,engagement_type_id,employment_spell_status_id,
      start_date,end_date,is_current,starting_salary,salary_frequency_id,employment_info_source_id,record_verification_status_id)
    VALUES ('${run.id}-before',${run.trainee},1,2,CURRENT_DATE-INTERVAL 18 MONTH,CURRENT_DATE-INTERVAL 11 MONTH,0,120000,2,2,2),
           ('${run.id}-unlinked',${run.prospect},1,1,CURRENT_DATE-INTERVAL 2 MONTH,NULL,1,9000,1,2,2);
    INSERT INTO salary_history(employment_id,trainee_id,salary_amount,salary_frequency_id,effective_from,
      employment_info_source_id,record_verification_status_id)
    SELECT @job,${run.trainee},200000,1,CURRENT_DATE-INTERVAL 1 DAY,2,record_verification_status_id
    FROM ref_record_verification_status WHERE status_code='REJECTED';
    INSERT INTO training_batches(batch_code,course_id,provider_id,center_id,program_id,start_date,end_date,capacity,batch_status_id)
    SELECT '${run.id}-venue-warnings',${run.course},${run.provider},${run.center},${run.program},
      CURRENT_DATE-INTERVAL 28 DAY,CURRENT_DATE+INTERVAL 3 DAY,10,batch_status_id
    FROM ref_batch_status WHERE status_code='ONGOING';
    SET @ongoing=LAST_INSERT_ID();
    INSERT INTO training_enrollments(enrollment_number,trainee_id,course_id,provider_id,center_id,batch_id,program_id,
      enrollment_status_id,enrollment_date,start_date)
    SELECT CONCAT('${run.id}-warn-',trainee_id),trainee_id,${run.course},${run.provider},${run.center},@ongoing,
      ${run.program},2,CURRENT_DATE-INTERVAL 28 DAY,CURRENT_DATE-INTERVAL 28 DAY FROM trainees
    WHERE trainee_id IN (${run.trainee},${run.prospect});
    INSERT INTO venue_bookings(provider_id,center_id,batch_id,venue_type,booking_status,batch_code,course_id,program_id,
      seats,venue_name,state_id,district_id,venue_capacity,requested_by)
    VALUES (${run.provider},${run.center},@completed,'TEMPORARY','COMPLETED','${run.id}-venue-old',${run.course},
      ${run.program},10,'Wage test venue',${run.state},${run.district},10,@provider),
      (${run.provider},${run.center},@ongoing,'TEMPORARY','APPROVED','${run.id}-venue-warnings',${run.course},
      ${run.program},10,'Warnings test venue',${run.state},${run.district},10,@provider);
    INSERT INTO venue_booking_sessions(booking_id,starts_at,ends_at,reserved_at)
    SELECT booking_id,TIMESTAMP(CURRENT_DATE-INTERVAL 9 MONTH,'09:00:00'),
      TIMESTAMP(CURRENT_DATE-INTERVAL 9 MONTH,'11:00:00'),NOW()
    FROM venue_bookings WHERE batch_code='${run.id}-venue-old';
    INSERT INTO venue_booking_sessions(booking_id,starts_at,ends_at,reserved_at)
    SELECT booking_id,TIMESTAMP(CURRENT_DATE-INTERVAL n DAY,'09:00:00'),
      TIMESTAMP(CURRENT_DATE-INTERVAL n DAY,'11:00:00'),NOW()
    FROM venue_bookings
    CROSS JOIN (SELECT 25 n UNION ALL SELECT 23 UNION ALL SELECT 20 UNION ALL SELECT 5 UNION ALL SELECT 4 UNION ALL SELECT 3) days
    WHERE batch_code='${run.id}-venue-warnings';
    INSERT INTO attendance_records(enrollment_id,trainee_id,batch_id,session_date,session_sequence,attendance_status_id,marked_at)
    SELECT e.enrollment_id,e.trainee_id,@ongoing,CURRENT_DATE-INTERVAL n DAY,1,IF(n>=14,1,2),NOW()
    FROM training_enrollments e
    CROSS JOIN (SELECT 25 n UNION ALL SELECT 23 UNION ALL SELECT 20 UNION ALL SELECT 5 UNION ALL SELECT 4 UNION ALL SELECT 3 UNION ALL SELECT 8) days
    WHERE e.batch_id=@ongoing AND ((e.trainee_id=${run.trainee} AND n<>8) OR (e.trainee_id=${run.prospect} AND n<>3));
    INSERT INTO batch_assessment_publications(assessment_id,batch_id,brief,published_by)
    VALUES (${run.assessment},@completed,'Warnings fixture',@provider);
    INSERT INTO trainee_assessments(assessment_id,enrollment_id,trainee_id,attempt_number,appeared_flag)
    VALUES (${run.assessment},@enrollment,${run.trainee},1,0);
    COMMIT;
    SELECT @job,CURRENT_DATE,
      (SELECT MIN(state_id) FROM states WHERE state_id<>${run.state} AND deleted_at IS NULL),
      (SELECT MIN(district_id) FROM districts WHERE state_id=${run.state} AND district_id<>${run.district} AND deleted_at IS NULL);
  `).split('\t');
  const [district, state, admin, trainee, provider] = await Promise.all(
    ['district', 'stateadmin', 'admin', 'trainee', 'provider'].map(role => login(request, run, role)));
  const get = async (headers = district, params = {}) => data(await request.get(dashboard + '/cohorts', { headers, params }));
  const before = await get();
  expect(before.wages.currentWages.map(row => row.count)).toEqual([1, 0, 1, 0]);
  expect(before.wages.pairedWages).toEqual({ trainees: 1, medianBeforePay: 10000, medianAfterPay: 20000, medianChangePct: 100 });
  expect(before.signals).toEqual([expect.objectContaining({
    attendanceDips: 1, assessmentLags: 1, candidatesWithSignal: 1, candidatesMonitored: 2,
  })]);
  expect(before.exits.sectors).toEqual([expect.objectContaining({ name: 'Sector not recorded', exits: 1 })]);
  expect(await get(admin, { districtId: run.district })).toEqual(before);
  expect(await get(state, { districtId: run.district })).toEqual(before);
  const trainingFilter = await get(district, { courseId: run.course });
  expect(trainingFilter.wages.currentWages.map(row => row.count)).toEqual([0, 0, 1, 0]);
  expect(trainingFilter.exits.sectors).toEqual([]);

  for (const path of ['/cohorts', '/wage-distributions', '/exit-areas', '/dropout-signals'].map(path => dashboard + path)
    .concat(exportsPath + '/json', exportsPath + '/csv')) {
    expect((await request.get(path, { headers: district, params: { districtId: otherDistrict } })).status()).toBe(403);
    expect((await request.get(path, { headers: state, params: { stateId: otherState } })).status()).toBe(403);
    expect((await request.get(path, { headers: provider })).status()).toBe(403);
  }
  await data(await request.post(`/api/v1/trainees/me/employment-history/${job}/pay-changes`, {
    headers: trainee, data: { effectiveFrom: today, pay: 32000, payFrequencyId: 1 },
  }), 201);
  sql(`UPDATE batch_assessment_publications SET starts_at=NOW()+INTERVAL 1 DAY WHERE assessment_id=${run.assessment};`);
  const scheduled = await get();
  expect(scheduled.wages.currentWages.map(row => row.count)).toEqual([1, 0, 0, 1]);
  expect(scheduled.wages.pairedWages).toEqual({ trainees: 1, medianBeforePay: 10000, medianAfterPay: 32000, medianChangePct: 220 });
  expect(scheduled.signals[0]).toMatchObject({ attendanceDips: 1, assessmentLags: 0 });
  sql(`UPDATE batch_assessment_publications SET starts_at=NOW()-INTERVAL 8 DAY WHERE assessment_id=${run.assessment};`);
  expect((await get()).signals[0].assessmentLags).toBe(1);
  sql(`UPDATE batch_assessment_publications SET completed_at=NOW() WHERE assessment_id=${run.assessment};`);
  const after = await get();
  expect(after.signals[0]).toMatchObject({ attendanceDips: 1, assessmentLags: 0, candidatesWithSignal: 1, candidatesMonitored: 2 });
  sql(`UPDATE training_batches SET start_date=CURRENT_DATE+INTERVAL 1 DAY WHERE batch_code='${run.id}-venue-warnings';`);
  expect((await get()).signals).toEqual([]);
  sql(`UPDATE training_batches SET start_date=CURRENT_DATE-INTERVAL 28 DAY WHERE batch_code='${run.id}-venue-warnings';`);
  const json = await request.get(exportsPath + '/json', { headers: district });
  expect(json.status()).toBe(200);
  expect(await json.json()).toEqual(after);

  await smoke.signIn('district', `/analytics/specialized?view=cohorts&stateId=${otherState}`, run);
  await expect(page.getByLabel('State', { exact: true })).toHaveValue(String(run.state));
  await expect(page.getByLabel('District', { exact: true })).toBeDisabled();
  await expect(page.getByRole('button', { name: 'Wages and early warnings', exact: true })).toHaveAttribute('aria-pressed', 'true');
  const wagePanel = page.getByRole('region', { name: /Pay before and after training/ });
  await expect(wagePanel.getByText('₹32,000', { exact: true })).toBeVisible();
  await expect(wagePanel.getByText('220%', { exact: true })).toBeVisible();
  const warnings = page.getByRole('table', { name: 'Attendance and assessment warnings' });
  await expect(warnings.getByRole('row', { name: /Smoke Training Provider 2 1 0 1/ })).toBeVisible();
  await expect(page.getByText('Suppressed', { exact: true })).toHaveCount(0);

  await page.getByRole('button', { name: 'Export MIS report', exact: true }).click();
  const dialog = page.getByRole('dialog', { name: 'Export MIS report' });
  await expect(dialog.getByLabel('Report', { exact: true })).toHaveValue('specialized-cohorts');
  await dialog.getByLabel('Save destination').selectOption('browser');
  const [csvResponse] = await Promise.all([
    smoke.waitApi('GET', exportsPath + '/csv'), dialog.getByRole('button', { name: 'Start export' }).click(),
  ]);
  expect(csvResponse.status()).toBe(200);
  const saveReport = page.getByRole('link', { name: 'Save to browser downloads' });
  await expect(saveReport).toBeVisible();
  const [download] = await Promise.all([
    page.waitForEvent('download'), saveReport.click(),
  ]);
  expect(download.suggestedFilename()).toBe('specialized-cohorts.csv');
  const rows = await readFile(await download.path(), 'utf8');
  expect(rows).toContain('Wages,Comparable pay records,,Median latest pay INR per month,32000');
  expect(rows).toContain('Smoke Training Provider,Attendance dip,1');
  expect(rows).toContain('Regional exits,Sector,Sector not recorded,Recorded exits,1');
});
