import { readFile } from 'node:fs/promises';
import { expect, test } from './support/browser.mjs';
import { quote, sql } from './support/database.mjs';

const reportPath = '/api/v1/dashboards/specialized/outreach';
const outcomesPath = '/api/v1/dashboards/specialized/outcomes';
const exportPath = '/api/v1/analytics/export/specialized-outreach';
const surveysPath = '/api/v1/trainees/me/followup-surveys';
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

test('outreach reflects survey assignments, direct reports and the real verification lifecycle', async ({ page, request, smoke }) => {
  const { run } = smoke;
  const [wave, waveExists, today, tomorrow, otherState, otherDistrict] = sql(`
    SET @wave=CONCAT('SIH-CAREER-AUTO-',CURDATE()-INTERVAL 13 DAY);
    SELECT @wave,EXISTS(SELECT 1 FROM followup_campaigns WHERE campaign_code=@wave),CURDATE(),CURDATE()+INTERVAL 1 DAY,
      (SELECT MIN(state_id) FROM states WHERE state_id<>${run.state} AND deleted_at IS NULL),
      (SELECT MIN(district_id) FROM districts WHERE state_id=${run.state} AND district_id<>${run.district} AND deleted_at IS NULL);
  `).split('\t');
  const recheck = run.id + '-recheck';
  try {
    sql(`
      START TRANSACTION;
      UPDATE trainees SET user_id=(SELECT user_id FROM users WHERE username=${quote(run.users.trainee2)})
        WHERE trainee_id=${run.prospect};
      INSERT INTO trainee_consents(trainee_id,consent_type_id,consent_status_id,purpose,policy_version,granted_at)
      VALUES (${run.prospect},2,1,'Outreach test consent','1.0',NOW());
      INSERT INTO followup_campaigns(campaign_code,campaign_name,followup_type_id,survey_id,scheduled_start_date,lifecycle_status_id)
      SELECT ${quote(wave)},'Automatic six-month employment follow-up',2,survey_id,CURDATE()-INTERVAL 13 DAY,1
      FROM surveys WHERE survey_code='SIH-CAREER-UPDATE'
      ON DUPLICATE KEY UPDATE followup_campaign_id=followup_campaigns.followup_campaign_id;
      INSERT INTO followup_tasks(followup_campaign_id,trainee_id,scheduled_date,followup_status_id)
      SELECT followup_campaign_id,${run.prospect},CURDATE()-INTERVAL 13 DAY,1 FROM followup_campaigns WHERE campaign_code=${quote(wave)};
      UPDATE employment_verification_requests SET requested_at=NOW()-INTERVAL 2 DAY,due_at=NOW()-INTERVAL 1 DAY
      WHERE employment_verification_request_id=${run.request};
      INSERT INTO employment_records(employment_number,trainee_id,employer_id,engagement_type_id,employment_spell_status_id,
        start_date,end_date,is_current,employment_info_source_id,record_verification_status_id)
      VALUES ('${run.id}-direct-job',${run.trainee},${run.employer},1,2,CURDATE()-INTERVAL 20 MONTH,CURDATE()-INTERVAL 10 MONTH,0,3,4);
      COMMIT;
    `);
    const [admin, state, district, trainee, prospect, employer] = await Promise.all(
      ['admin', 'stateadmin', 'district', 'trainee', 'trainee2', 'employer'].map(role => login(request, run, role)));
    const get = async (headers = district, params = {}) => data(await request.get(reportPath, { headers, params }));
    const before = await get();
    expect(before.followups).toEqual([
      { source: 'AUTOMATIC', scheduled: 1, due: 1, upcoming: 0, completed: 0, unavailable: 0, cancelled: 0 },
      { source: 'MANUAL', scheduled: 1, due: 0, upcoming: 0, completed: 0, unavailable: 1, cancelled: 0 },
    ]);
    expect(before.requests).toMatchObject({ open: 1, overdue: 1, verified: 0, rejected: 0 });
    expect(before.directJobs).toEqual({ traineeReported: 0, employerConfirmed: 1 });
    expect(before.methods).toEqual([]);
    expect(await get(admin, { districtId: run.district })).toEqual(before);
    expect(await get(state, { districtId: run.district })).toEqual(before);
    for (const path of [reportPath, exportPath + '/json', exportPath + '/csv']) {
      expect((await request.get(path, { headers: district, params: { districtId: otherDistrict } })).status()).toBe(403);
      expect((await request.get(path, { headers: state, params: { stateId: otherState } })).status()).toBe(403);
      expect((await request.get(path, { headers: employer })).status()).toBe(403);
    }

    await data(await request.post('/api/v1/trainees/me/employment-history', { headers: prospect,
      data: { jobTitle: 'Workshop technician', startDate: today, payFrequencyId: 1 } }));
    expect((await get()).directJobs).toEqual({ traineeReported: 1, employerConfirmed: 1 });
    expect((await get()).requests).toEqual(before.requests);

    sql(`INSERT INTO trainee_consents(trainee_id,consent_type_id,consent_status_id,purpose,policy_version,granted_at)
      VALUES (${run.trainee},2,1,'Outreach test consent','1.0',NOW());`);
    expect((await get()).followups[1]).toMatchObject({ due: 1, unavailable: 0 });
    await data(await request.post(`${surveysPath}/${run.task}/responses`, { headers: trainee,
      data: { versionId: run.version, answers: [{ questionId: run.question, yes: true }] } }), 201);
    const staffSurveys = '/api/v1/career-progress/candidates/' + run.trainee + '/surveys';
    const campaign = (await data(await request.get(staffSurveys, { headers: admin }))).campaigns
      .find(row => row.name === 'Employment outcome follow-up');
    await data(await request.post(staffSurveys, { headers: admin,
      data: { campaignId: campaign.id, scheduledOn: tomorrow } }), 201);

    const careerUpdate = surveysPath + '/career-update';
    const form = await data(await request.get(careerUpdate, { headers: trainee }));
    const workStatus = form.questions[0];
    await data(await request.post(careerUpdate, { headers: trainee, data: {
      versionId: form.versionId, answers: [{ questionId: workStatus.id, optionIds: [workStatus.options[0].id] }],
    } }), 201);
    const withResponses = await get();
    expect(withResponses.followups[1]).toMatchObject({ scheduled: 2, due: 0, upcoming: 1, completed: 1 });
    expect(withResponses.surveys).toEqual(expect.arrayContaining([
      expect.objectContaining({ purposeCode: 'RETENTION_6M', assigned: 1, due: 0, assignedSubmitted: 1, directSubmitted: 0 }),
      expect.objectContaining({ purposeCode: 'EMPLOYMENT_OUTCOME', assigned: 2, due: 1, assignedSubmitted: 0, directSubmitted: 1 }),
    ]));
    const outcomes = await data(await request.get(outcomesPath, { headers: district }));
    expect(outcomes.followups).toEqual(withResponses.followups.map(({ source, scheduled, due, completed }) =>
      ({ source, scheduled, due, completed })));

    const verdict = async (id, decision, evidence) => data(await request.post(`/api/v1/employer/verifications/${id}/verdict`, {
      headers: employer, multipart: {
        verdict: { name: 'verdict.json', mimeType: 'application/json', buffer: Buffer.from(JSON.stringify(decision)) },
        ...(evidence ? { evidence: { name: 'outreach-test.pdf', mimeType: 'application/pdf', buffer: evidence } } : {}),
      },
    }), 201);
    await verdict(run.request, { decision: 'DISPUTE', rejectionReasonId: 2, notes: 'Verification fixture dispute' });
    const afterDispute = await get();
    expect(afterDispute.requests).toMatchObject({ open: 0, overdue: 0, verified: 0, rejected: 1 });
    expect(afterDispute.methods).toEqual([expect.objectContaining({ methodCode: 'EMPLOYER_PORTAL',
      recorded: 1, verified: 0, rejected: 1, withEvidence: 0 })]);
    const reverificationId = Number(sql(`
      INSERT INTO employment_verification_requests(request_number,employment_id,trainee_id,employer_id,
        cycle_number,is_reverification,employment_verification_request_status_id,due_at)
      SELECT ${quote(recheck)},employment_id,trainee_id,employer_id,2,1,1,NOW()+INTERVAL 2 DAY
      FROM employment_verification_requests WHERE employment_verification_request_id=${run.request};
      SELECT LAST_INSERT_ID();
    `));
    await verdict(reverificationId, { decision: 'ATTEST' }, Buffer.from('%PDF-1.4\n% Outreach test payslip\n%%EOF\n'));
    const after = await get();
    expect(after.requests).toMatchObject({ open: 0, overdue: 0, verified: 1, rejected: 1 });
    expect(after.methods).toEqual([expect.objectContaining({ methodCode: 'EMPLOYER_PORTAL',
      recorded: 1, verified: 1, rejected: 0, withEvidence: 1 })]);

    await smoke.signIn('district', `/analytics/specialized?view=outreach&stateId=${otherState}`);
    await expect(page.getByLabel('State', { exact: true })).toHaveValue(String(run.state));
    await expect(page.getByLabel('District', { exact: true })).toBeDisabled();
    await expect(page.getByRole('button', { name: 'Outreach and verification', exact: true })).toHaveAttribute('aria-pressed', 'true');
    await expect(page.getByRole('row', { name: /Staff assigned 2 0 1 1 0 0/ })).toBeVisible();
    await expect(page.getByRole('row', { name: /Employer portal confirmation 1 1 0 0 1/ })).toBeVisible();
    await expect(page.getByText('Suppressed', { exact: true })).toHaveCount(0);

    const json = await request.get(exportPath + '/json', { headers: district });
    expect(json.status()).toBe(200);
    expect(await json.json()).toEqual(after);
    await page.getByRole('button', { name: 'Export MIS report', exact: true }).click();
    const dialog = page.getByRole('dialog', { name: 'Export MIS report' });
    await expect(dialog.getByLabel('Report', { exact: true })).toHaveValue('specialized-outreach');
    await dialog.getByLabel('Save destination').selectOption('browser');
    await dialog.getByRole('button', { name: 'Start export' }).click();
    const [download] = await Promise.all([
      page.waitForEvent('download'), page.getByRole('link', { name: 'Save to browser downloads' }).click(),
    ]);
    expect(download.suggestedFilename()).toBe('specialized-outreach.csv');
    const csv = await readFile(await download.path(), 'utf8');
    expect(csv).toContain('Q19,MANUAL,,Upcoming,1');
    expect(csv).toContain('Q20,Employment outcome,,Direct submissions,1');
    expect(csv).toContain('Q21,Verification requests,,Rejected or disputed,1');
    expect(csv).toContain('Q22,Employer portal confirmation,,With evidence,1');
  } finally {
    sql(`
      SET @recheck=(SELECT employment_verification_request_id FROM employment_verification_requests WHERE request_number=${quote(recheck)});
      DELETE e FROM employment_verification_evidence e JOIN employment_verifications v USING (employment_verification_id)
      WHERE v.employment_verification_request_id=@recheck;
      DELETE FROM employment_verifications WHERE employment_verification_request_id=@recheck;
      DELETE FROM employment_verification_requests WHERE employment_verification_request_id=@recheck;
      DELETE t FROM followup_tasks t JOIN followup_campaigns c USING (followup_campaign_id)
      WHERE t.trainee_id=${run.prospect} AND c.campaign_code=${quote(wave)};
      ${waveExists === '0' ? `DELETE c FROM followup_campaigns c LEFT JOIN followup_tasks t USING (followup_campaign_id)
        WHERE c.campaign_code=${quote(wave)} AND t.followup_task_id IS NULL;` : ''}
    `);
  }
});
