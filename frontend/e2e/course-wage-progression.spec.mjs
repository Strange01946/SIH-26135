import { randomBytes } from 'node:crypto';
import { expect, test as browserTest } from './support/browser.mjs';
import { quote, sql } from './support/database.mjs';
import { cleanFixtures, seedFixtures } from './support/fixtures.mjs';

const test = browserTest.extend({
  wageFixtures: async ({}, use) => {
    const id = 'p314_' + randomBytes(5).toString('hex');
    try {
      await use(seedFixtures(id));
    } finally {
      cleanFixtures(id);
    }
  },
});

const history = '/api/v1/trainees/me/employment-history';
const economic = '/api/v1/dashboards/economic-outcomes';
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

test('course pay medians use the same trainees and show first pay before any pairs exist', async ({ page, request, smoke, wageFixtures: run }) => {
  const [enrollmentA, enrollmentB, outlierJob, started, yesterday, today, tomorrow] = sql(`
    START TRANSACTION;
    UPDATE trainees SET user_id=(SELECT user_id FROM users WHERE username=${quote(run.users.trainee2)})
      WHERE trainee_id=${run.prospect};
    INSERT INTO trainees(registration_number,first_name,last_name,gender_id,state_id,district_id,current_employment_status_id,profile_status_id)
    VALUES (${quote(run.uploadCandidate)},'Wage fixture','Smoke',2,${run.state},${run.district},3,3);
    SET @outlier=LAST_INSERT_ID();
    UPDATE training_batches SET start_date=CURDATE()-INTERVAL 10 MONTH,end_date=CURDATE()-INTERVAL 9 MONTH
      WHERE batch_code='${run.id}-assess-batch';
    UPDATE training_enrollments SET enrollment_status_id=3,enrollment_date=CURDATE()-INTERVAL 10 MONTH,
      start_date=CURDATE()-INTERVAL 10 MONTH,actual_completion_date=CURDATE()-INTERVAL 9 MONTH
      WHERE enrollment_number='${run.id}-assess-enroll';
    SET @first=(SELECT enrollment_id FROM training_enrollments WHERE enrollment_number='${run.id}-assess-enroll');
    INSERT INTO training_enrollments(enrollment_number,trainee_id,course_id,provider_id,center_id,batch_id,program_id,
      enrollment_status_id,enrollment_date,start_date,actual_completion_date)
    SELECT CONCAT('${run.id}-wage-',t.trainee_id),t.trainee_id,b.course_id,b.provider_id,b.center_id,b.batch_id,b.program_id,
      3,b.start_date,b.start_date,b.end_date FROM training_batches b
    CROSS JOIN trainees t WHERE b.batch_code='${run.id}-assess-batch' AND t.trainee_id IN (${run.prospect},@outlier);
    SET @second=(SELECT enrollment_id FROM training_enrollments WHERE trainee_id=${run.prospect} AND enrollment_number LIKE '${run.id}-wage-%');
    SET @third=(SELECT enrollment_id FROM training_enrollments WHERE trainee_id=@outlier AND enrollment_number LIKE '${run.id}-wage-%');
    UPDATE employment_records SET starting_salary=240000,salary_frequency_id=2,employment_info_source_id=3,
      record_verification_status_id=4 WHERE employment_number='${run.id}-employment';
    INSERT INTO employment_records(employment_number,trainee_id,enrollment_id,engagement_type_id,employment_spell_status_id,
      start_date,starting_salary,salary_frequency_id,employment_info_source_id,record_verification_status_id)
    VALUES ('${run.id}-wage-outlier',@outlier,@third,1,1,CURDATE()-INTERVAL 8 MONTH,10000,1,2,2);
    SET @outlier_job=LAST_INSERT_ID();
    COMMIT;
    SELECT @first,@second,@outlier_job,CURDATE()-INTERVAL 8 MONTH,CURDATE()-INTERVAL 1 DAY,CURDATE(),CURDATE()+INTERVAL 1 DAY;
  `).split('\t');
  const jobA = Number(sql(`SELECT employment_id FROM employment_records WHERE employment_number='${run.id}-employment';`));
  const [trainee, prospect, officer, employer] = await Promise.all(
    ['trainee', 'trainee2', 'district', 'employer'].map(role => login(request, run, role)));
  const jobB = await data(await request.post(history, { headers: prospect, data: {
    jobTitle: 'Workshop technician', startDate: started, pay: 40000, payFrequencyId: 1,
    enrollmentId: Number(enrollmentB), trainingEnrollmentIds: [Number(enrollmentB)],
  } }));
  const payChanges = jobId => `${history}/${jobId}/pay-changes`;
  const change = (jobId, headers, effectiveFrom, pay) => request.post(payChanges(jobId), {
    headers, data: { effectiveFrom, pay, payFrequencyId: 1 },
  });
  const report = async () => (await data(await request.get(economic, { headers: officer })))
    .courseWageProgression.find(row => row.courseId === run.course);

  const initial = await report();
  expect(initial).toMatchObject({
    spellCount: 3, pairedTraineeCount: 0, firstPaySampleCount: 3,
    avgFirstRecordedSalary: 23333.33, medianFirstRecordedSalary: 20000,
  });
  expect(initial.medianLatestRecordedSalary ?? null).toBeNull();
  expect(initial.medianSalaryChangePct ?? null).toBeNull();
  await smoke.signIn('district', '/analytics?view=wages', run);
  const table = page.getByRole('table', { name: 'Wage progression by course' });
  const values = table.getByRole('row').filter({ hasText: run.id });
  await expect(values.getByRole('cell', { name: /₹20,000\s*Starting pay only · 3 trainees/ })).toBeVisible();
  await expect(values.getByRole('cell', { name: '0', exact: true })).toBeVisible();
  await expect(values.getByRole('cell', { name: 'No data', exact: true })).toHaveCount(2);
  await page.getByRole('button', { name: 'Sign Out' }).click();
  expect((await change(jobA, prospect, today, 22000)).status()).toBe(404);
  expect((await change(jobA, employer, today, 22000)).status()).toBe(403);
  expect((await change(jobA, trainee, started, 22000)).status()).toBe(400);
  expect((await change(jobA, trainee, tomorrow, 22000)).status()).toBe(400);

  await smoke.signIn('trainee', '/trainee/journey', run);
  const job = page.getByRole('listitem').filter({ hasText: 'Employer-confirmed' });
  await job.getByRole('button', { name: 'Record pay change', exact: true }).click();
  const form = page.getByRole('dialog', { name: 'Record pay change' });
  await expect(form.getByText(/Primary training for MIS/)).toBeVisible();
  await form.getByLabel('Effective date').fill(today);
  await form.getByLabel('New pay in INR').fill('22000');
  await form.getByLabel('Pay frequency').selectOption('1');
  const [saved] = await Promise.all([smoke.waitApi('POST', payChanges(jobA)),
    form.getByRole('button', { name: 'Save pay change' }).click()]);
  await data(saved, 201);
  await expect(page.getByText('Pay change saved.', { exact: true })).toBeVisible();
  await expect(job.getByText(/Latest recorded pay/)).toContainText('22,000');
  await expect(job.getByText(/Starting pay/)).toContainText('2,40,000');
  expect((await change(jobA, trainee, today, 23000)).status()).toBe(409);
  // Backdated observations leave the latest effective pay and the original training link in place.
  await data(await change(jobA, trainee, yesterday, 21000), 201);
  expect(sql(`SELECT enrollment_id,starting_salary FROM employment_records WHERE employment_id=${jobA};`))
    .toBe(`${enrollmentA}\t240000.00`);
  expect(await report()).toMatchObject({
    pairedTraineeCount: 1, firstPaySampleCount: 1,
    medianFirstRecordedSalary: 20000, medianLatestRecordedSalary: 22000, medianSalaryChangePct: 10,
  });

  await data(await change(jobB, prospect, yesterday, 48000), 201);
  expect(await report()).toMatchObject({
    pairedTraineeCount: 2, firstPaySampleCount: 2,
    medianFirstRecordedSalary: 30000, medianLatestRecordedSalary: 35000, medianSalaryChangePct: 15,
  });
  sql(`
    START TRANSACTION;
    INSERT INTO salary_history(employment_id,trainee_id,salary_amount,salary_frequency_id,effective_from,
      employment_info_source_id,record_verification_status_id)
    SELECT employment_id,trainee_id,20000,1,CURRENT_DATE,2,2 FROM employment_records WHERE employment_id=${outlierJob};
    INSERT INTO salary_history(employment_id,trainee_id,salary_amount,salary_frequency_id,effective_from,
      employment_info_source_id,record_verification_status_id)
    SELECT employment_id,trainee_id,90000,1,CURRENT_DATE+INTERVAL 1 DAY,2,2
    FROM employment_records WHERE employment_id=${outlierJob};
    INSERT INTO employment_records(employment_number,trainee_id,enrollment_id,engagement_type_id,employment_spell_status_id,
      start_date,end_date,is_current,starting_salary,salary_frequency_id,employment_info_source_id,record_verification_status_id)
    VALUES ('${run.id}-wage-old',${run.trainee},${enrollmentA},1,2,${quote(started)}-INTERVAL 21 DAY,
      ${quote(started)}-INTERVAL 1 DAY,0,10000,1,2,2);
    SET @earlier=LAST_INSERT_ID();
    INSERT INTO salary_history(employment_id,trainee_id,salary_amount,salary_frequency_id,effective_from,
      employment_info_source_id,record_verification_status_id)
    VALUES (@earlier,${run.trainee},60000,1,${quote(started)}-INTERVAL 7 DAY,2,2);
    COMMIT;
  `);
  expect(await report()).toMatchObject({
    spellCount: 4, pairedTraineeCount: 3, firstPaySampleCount: 3,
    medianFirstRecordedSalary: 20000, medianLatestRecordedSalary: 22000, medianSalaryChangePct: 20, avgSalaryChangePct: 43.33,
  });
  await data(await change(jobB, prospect, today, 40000), 201);
  expect(await report()).toMatchObject({ pairedTraineeCount: 3, medianSalaryChangePct: 10, medianLatestRecordedSalary: 22000 });

  await page.getByRole('button', { name: 'Sign Out' }).click();
  await smoke.signIn('district', '/analytics?view=wages', run);
  await expect(table.getByRole('button', { name: /Median first pay/ })).toBeVisible();
  await expect(table.getByRole('button', { name: /Median latest pay/ })).toBeVisible();
  await expect(table.getByRole('button', { name: /Median wage growth/ })).toBeVisible();
  await expect(values.getByRole('cell', { name: '₹20,000', exact: true })).toBeVisible();
  await expect(values.getByRole('cell', { name: '₹22,000', exact: true })).toBeVisible();
  await expect(values.getByRole('cell', { name: '3', exact: true })).toBeVisible();
  await expect(values.getByRole('cell', { name: '10%', exact: true })).toBeVisible();
});
