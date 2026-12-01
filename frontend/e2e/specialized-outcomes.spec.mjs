import { readFile } from 'node:fs/promises';
import { randomBytes } from 'node:crypto';
import { expect, test as liveTest } from './support/browser.mjs';
import { quote, sql } from './support/database.mjs';
import { cleanFixtures, seedFixtures } from './support/fixtures.mjs';

const reportPath = '/api/v1/dashboards/specialized/outcomes';
const exportPath = '/api/v1/analytics/export/specialized-outcomes';
const career = '/api/v1/career-skills';
const jobHistory = '/api/v1/trainees/me/employment-history';
const careerUpdate = '/api/v1/trainees/me/followup-surveys/career-update';
const auth = (token) => ({ Authorization: 'Bearer ' + token });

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

const test = liveTest.extend({
  outcomesRun: async ({}, use) => {
    const id = 'p314_' + randomBytes(5).toString('hex');
    try {
      await use(seedFixtures(id));
    } finally {
      cleanFixtures(id);
    }
  },
});

test('scoped dashboard and downloads report current employment, follow-ups, skills and exit outcomes', async ({
  page, request, smoke, outcomesRun: run,
}) => {
  const [startedOn, endedOn, wave, waveExists, outsideState, outsideDistrict, role, skill, skillName, basic] = sql(`
    SELECT CURDATE()-INTERVAL 7 MONTH,CURDATE()-INTERVAL 3 MONTH,
      CONCAT('SIH-CAREER-AUTO-',CURDATE()-INTERVAL 11 DAY),
      EXISTS(SELECT 1 FROM followup_campaigns WHERE campaign_code=CONCAT('SIH-CAREER-AUTO-',CURDATE()-INTERVAL 11 DAY)),
      (SELECT MIN(state_id) FROM states WHERE state_id<>${run.state} AND deleted_at IS NULL),
      (SELECT MIN(district_id) FROM districts WHERE state_id=${run.state} AND district_id<>${run.district} AND deleted_at IS NULL),
      (SELECT job_role_id FROM job_roles WHERE job_role_code='${run.id}-role'),
      s.skill_id,s.skill_name,(SELECT skill_level_id FROM skill_levels WHERE level_name='Basic')
    FROM skills s WHERE s.deleted_at IS NULL AND s.lifecycle_status_id=1 ORDER BY s.skill_id LIMIT 1;
  `).split('\t');
  expect(Number(basic)).toBeGreaterThan(0);
  try {
    const enrollment = Number(sql(`
      START TRANSACTION;
      UPDATE trainees SET user_id=(SELECT user_id FROM users WHERE username=${quote(run.users.trainee2)})
        WHERE trainee_id=${run.prospect} AND registration_number=${quote(run.enrollmentCandidate)};
      UPDATE training_batches SET start_date=CURDATE()-INTERVAL 10 MONTH,end_date=CURDATE()-INTERVAL 9 MONTH
        WHERE batch_code='${run.id}-assess-batch';
      UPDATE training_enrollments SET actual_completion_date=CURDATE()-INTERVAL 9 MONTH,enrollment_status_id=3,
        enrollment_date=CURDATE()-INTERVAL 10 MONTH,start_date=CURDATE()-INTERVAL 10 MONTH
        WHERE enrollment_number='${run.id}-assess-enroll';
      INSERT INTO training_enrollments(enrollment_number,trainee_id,course_id,provider_id,center_id,batch_id,program_id,
        enrollment_status_id,enrollment_date,start_date,actual_completion_date)
      SELECT '${run.id}-completed',${run.prospect},course_id,provider_id,center_id,batch_id,program_id,
        3,start_date,start_date,end_date FROM training_batches WHERE batch_code='${run.id}-assess-batch';
      SET @added=LAST_INSERT_ID();
      UPDATE employment_records SET end_date=CURDATE()-INTERVAL 7 MONTH,is_current=0,employment_spell_status_id=2,
        employment_info_source_id=3 WHERE employment_number='${run.id}-employment';
      SET @previous=(SELECT employment_id FROM employment_records WHERE employment_number='${run.id}-employment');
      INSERT INTO employment_exit_events(employment_id,trainee_id,enrollment_id,separation_date,employment_exit_reason_id,
        separation_nature_id,employment_info_source_id,record_verification_status_id)
      SELECT employment_id,trainee_id,enrollment_id,end_date,2,1,3,1 FROM employment_records WHERE employment_id=@previous;
      SET @exit=LAST_INSERT_ID();
      INSERT INTO trainee_unemployment_events(trainee_id,period_number,start_date,labour_status_id,unemployment_reason_id,
        preceding_employment_id,employment_exit_event_id,employment_info_source_id,record_verification_status_id)
      SELECT trainee_id,1,end_date,1,3,employment_id,@exit,3,1 FROM employment_records WHERE employment_id=@previous;
      INSERT INTO employment_records(employment_number,trainee_id,employer_id,engagement_type_id,employment_spell_status_id,
        start_date,employment_info_source_id,record_verification_status_id,updated_at)
      VALUES ('${run.id}-reemployed',${run.trainee},${run.employer},1,1,CURDATE(),3,1,NOW()-INTERVAL 1 HOUR);
      INSERT INTO trainee_consents(trainee_id,consent_type_id,consent_status_id,purpose,policy_version,granted_at)
      VALUES (${run.trainee},2,1,'Outcome reporting fixture','1.0',NOW()),
             (${run.prospect},2,1,'Outcome reporting fixture','1.0',NOW());
      INSERT INTO trainee_training_interests(trainee_id,batch_id,decision)
      SELECT ${run.prospect},batch_id,'INTERESTED' FROM training_batches WHERE batch_code='${run.id}-assess-batch';
      INSERT INTO job_role_skills(job_role_id,skill_id,required_skill_level_id,skill_importance_id)
      SELECT ${Number(role)},${Number(skill)},${Number(basic)},skill_importance_id
      FROM ref_skill_importance WHERE importance_code='MANDATORY';
      INSERT INTO followup_campaigns(campaign_code,campaign_name,followup_type_id,survey_id,scheduled_start_date,lifecycle_status_id)
      SELECT ${quote(wave)},'Automatic six-month employment follow-up',2,survey_id,CURDATE()-INTERVAL 11 DAY,1
      FROM surveys WHERE survey_code='SIH-CAREER-UPDATE'
      ON DUPLICATE KEY UPDATE followup_campaign_id=followup_campaigns.followup_campaign_id;
      INSERT INTO followup_tasks(followup_campaign_id,trainee_id,enrollment_id,scheduled_date,followup_status_id)
      SELECT followup_campaign_id,${run.prospect},@added,CURDATE()-INTERVAL 11 DAY,1
      FROM followup_campaigns WHERE campaign_code=${quote(wave)};
      COMMIT;
      SELECT @added;
    `));
    const [admin, prospect, trainee, officer, stateAdmin, provider] = await Promise.all(
      ['admin', 'trainee2', 'trainee', 'district', 'stateadmin', 'provider'].map((role) => login(request, run, role)));
    const job = { jobTitle: 'Workshop technician', startDate: startedOn, endDate: endedOn, payFrequencyId: 1,
      enrollmentId: enrollment, trainingEnrollmentIds: [enrollment] };
    await data(await request.post(jobHistory, { headers: prospect, data: job }));
    await data(await request.put(career + '/me', { headers: prospect, data: { revision: 0,
      desiredRoleId: Number(role), skills: [] } }));

    const get = async (headers = officer, params = {}) => data(await request.get(reportPath, { headers, params }));
    const original = await get();
    expect(original.retention).toEqual([
      { months: 3, eligibleTrainees: 2, retainedTrainees: 1, ratePct: 50 },
      { months: 6, eligibleTrainees: 2, retainedTrainees: 0, ratePct: 0 },
      expect.objectContaining({ months: 12, eligibleTrainees: 0, retainedTrainees: 0 }),
    ]);
    expect(original.retention[2].ratePct ?? null).toBeNull();
    expect(original.followups).toEqual([
      { source: 'AUTOMATIC', scheduled: 1, due: 1, completed: 0 },
      { source: 'MANUAL', scheduled: 1, due: 1, completed: 0 },
    ]);
    expect(original.skillGaps).toEqual([{ skillId: Number(skill), skill: skillName, trainees: 1,
      missingLevels: 1, belowRequiredLevels: 0 }]);
    expect(original.trainingChoices).toEqual({ interested: 1, dismissed: 0, interestedAndEnrolled: 1 });
    expect(original.unemployment).toMatchObject({ currentTrainees: 1, periods: 1, reemployedPeriods: 1, reemploymentRatePct: 100 });
    expect(original.unemploymentReasons).toEqual([expect.objectContaining({ reason: 'Lack of jobs', periods: 1 })]);
    expect(original.exitReasons).toEqual(expect.arrayContaining([
      expect.objectContaining({ reason: 'Better opportunity', events: 1 }),
      expect.objectContaining({ reason: 'Reason not reported', events: 1 }),
    ]));
    expect(original.separations).toEqual({ voluntary: 1, involuntary: 0, other: 1 });
    expect(await get(admin, { districtId: run.district })).toEqual(original);
    expect(await get(stateAdmin, { districtId: run.district })).toEqual(original);
    const headline = await data(await request.get('/api/v1/dashboards/kpis', { headers: officer, params: { executive: true } }));
    expect(headline.executiveKpis.kpis.find((metric) => metric.key === 'retention6m').current.value).toBe(0);

    for (const path of [reportPath, exportPath + '/json', exportPath + '/csv']) {
      expect((await request.get(path, { headers: officer, params: { districtId: outsideDistrict } })).status()).toBe(403);
      expect((await request.get(path, { headers: stateAdmin, params: { stateId: outsideState } })).status()).toBe(403);
      expect((await request.get(path, { headers: provider })).status()).toBe(403);
    }
    const form = await data(await request.get(careerUpdate, { headers: trainee }));
    const workStatus = form.questions[0];
    const unemployed = workStatus.options.find(({ label }) => label === 'Unemployed');
    await data(await request.post(careerUpdate, { headers: trainee, data: {
      versionId: form.versionId, answers: [{ questionId: workStatus.id, optionIds: [unemployed.id] }],
    } }), 201);
    await data(await request.put(career + '/me', { headers: prospect, data: { revision: 1,
      desiredRoleId: Number(role), skills: [{ name: skillName, levelId: Number(basic) }] } }));
    const updated = await get();
    expect(updated.unemployment.currentTrainees).toBe(2);
    expect(updated.unemployment.periods).toBe(1);
    expect(updated.retention).toEqual(original.retention);
    expect(updated.skillGaps).toEqual([]);

    await smoke.signIn('district', `/analytics/specialized?stateId=${outsideState}&view=outcomes`, run);
    await expect(page.getByLabel('State', { exact: true })).toHaveValue(String(run.state));
    await expect(page.getByLabel('District', { exact: true })).toBeDisabled();
    const milestones = page.getByRole('list', { name: 'Retention by milestone' });
    await expect(milestones.getByText('50%', { exact: true })).toBeVisible();
    await expect(milestones.getByText('No data', { exact: true })).toBeVisible();
    await expect(page.getByRole('row', { name: /Reason not reported.*Not classified/ })).toBeVisible();
    await expect(page.getByText('Suppressed', { exact: true })).toHaveCount(0);
    const byGender = page.getByLabel('Gender', { exact: true });
    await byGender.selectOption('MALE');
    await expect(milestones.getByText('100%', { exact: true })).toHaveCount(1);
    await byGender.selectOption('');
    await expect(milestones.getByText('50%', { exact: true })).toBeVisible();

    const jsonExport = await request.get(exportPath + '/json', { headers: officer });
    expect(jsonExport.status()).toBe(200);
    expect(await jsonExport.json()).toEqual(updated);
    await page.getByRole('button', { name: 'Export MIS report', exact: true }).click();
    const dialog = page.getByRole('dialog', { name: 'Export MIS report' });
    await expect(dialog.getByLabel('Report', { exact: true })).toHaveValue('specialized-outcomes');
    await dialog.getByLabel('Save destination').selectOption('browser');
    await dialog.getByRole('button', { name: 'Start export' }).click();
    const [download] = await Promise.all([
      page.waitForEvent('download'), page.getByRole('link', { name: 'Save to browser downloads' }).click(),
    ]);
    expect(download.suggestedFilename()).toBe('specialized-outcomes.csv');
    const contents = await readFile(await download.path(), 'utf8');
    expect(contents).toContain('Q12,3 months,,Retained trainees,1');
    expect(contents).toContain('Q12,Employment follow-ups,AUTOMATIC,Open and due,1');
    expect(contents).toContain('Q15,Unemployment,,Currently recorded as unemployed,2');
    expect(contents).toContain('Q18,Separations,,Other or unclassified exits,1');
  } finally {
    sql(`
      DELETE FROM trainee_unemployment_events WHERE trainee_id=${run.trainee};
      DELETE FROM employment_exit_events WHERE trainee_id=${run.trainee};
      DELETE t FROM followup_tasks t JOIN followup_campaigns f USING (followup_campaign_id)
        WHERE t.trainee_id=${run.prospect} AND f.campaign_code=${quote(wave)};
      ${waveExists === '0' ? `DELETE f FROM followup_campaigns f LEFT JOIN followup_tasks t USING (followup_campaign_id)
        WHERE f.campaign_code=${quote(wave)} AND t.followup_task_id IS NULL;` : ''}
    `);
  }
});
