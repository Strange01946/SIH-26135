import { randomBytes } from 'node:crypto';
import { expect, test as liveTest } from './support/browser.mjs';
import { quote, sql } from './support/database.mjs';
import { cleanFixtures, seedFixtures } from './support/fixtures.mjs';

const root = '/api/v1/recruitment';
const auth = ({ accessToken }) => ({ Authorization: `Bearer ${accessToken}` });

const test = liveTest.extend({
  invitationRun: async ({}, use) => {
    const id = 'p314_' + randomBytes(5).toString('hex');
    try {
      await use(seedFixtures(id));
    } finally {
      cleanFixtures(id);
    }
  },
});

async function read(response, status = 200) {
  const body = await response.json();
  expect(response.status(), JSON.stringify(body)).toBe(status);
  return body.data;
}

async function login(request, run, role) {
  return auth(await read(await request.post('/api/v1/auth/login', {
    data: { usernameOrEmail: run.users[role], password: run.password },
  })));
}

test('vacancy shortlist shares work history before applying and invitations use ordinary recruitment', async ({ page, request, smoke, invitationRun: run }) => {
  test.setTimeout(115_000);
  const custom = `Avionics testing ${run.id}`;
  const [hire, reject, skill, role] = sql(`
    INSERT INTO trainees(user_id,registration_number,first_name,gender_id,email,state_id,district_id,
      current_employment_status_id,profile_status_id,education_level_id)
    SELECT user_id,'${run.id}-recruit-hire','Neel Match',2,email,${run.state},${run.district},1,3,2
      FROM users WHERE username='${run.users.recruitmentHire}';
    SET @hire=LAST_INSERT_ID();
    INSERT INTO trainees(user_id,registration_number,first_name,gender_id,email,state_id,district_id,
      current_employment_status_id,profile_status_id,education_level_id)
    SELECT user_id,'${run.id}-recruit-reject','Asha Match',1,email,${run.state},${run.district},1,3,2
      FROM users WHERE username='${run.users.recruitmentReject}';
    SET @reject=LAST_INSERT_ID();
    UPDATE trainees SET education_level_id=2 WHERE trainee_id=${run.trainee};
    INSERT INTO trainee_consents(trainee_id,consent_type_id,consent_status_id,purpose,policy_version,granted_at)
      SELECT t.trainee_id,c.consent_type_id,1,'Recruitment invitation test','1.0',NOW()
      FROM trainees t CROSS JOIN ref_consent_type c
      WHERE (t.trainee_id IN (@hire,@reject) AND c.consent_code IN ('EMPLOYER_SHARING','DATA_PROCESSING'))
        OR (t.trainee_id=${run.trainee} AND c.consent_code='EMPLOYER_SHARING');
    SET @skill=(SELECT skill_id FROM skills WHERE deleted_at IS NULL AND lifecycle_status_id=1 ORDER BY skill_id LIMIT 1);
    INSERT INTO trainee_skills(trainee_id,skill_name,skill_id,skill_level_id)
      SELECT @hire,skill_name,skill_id,2 FROM skills WHERE skill_id=@skill
      UNION ALL SELECT @reject,skill_name,skill_id,2 FROM skills WHERE skill_id=@skill;
    INSERT INTO trainee_skills(trainee_id,skill_name,skill_level_id)
      VALUES (${run.trainee},${quote(custom.toUpperCase())},2),(@hire,${quote(custom)},2),(@reject,${quote(custom)},1);
    INSERT INTO trainee_skill_evidence(assessment_id,trainee_id,skill_id,skill_level_id)
      VALUES (${run.assessment},${run.trainee},@skill,2);
    INSERT INTO course_skills(course_id,skill_id,taught_skill_level_id,skill_importance_id)
      VALUES (${run.course},@skill,2,1);
    INSERT INTO training_enrollments(enrollment_number,trainee_id,course_id,provider_id,center_id,batch_id,program_id,
      enrollment_status_id,enrollment_date,start_date,actual_completion_date)
      SELECT '${run.id}-invite-training',@hire,course_id,provider_id,center_id,batch_id,program_id,3,start_date,start_date,end_date
      FROM training_batches WHERE batch_code='${run.id}-assess-batch';
    INSERT INTO trainee_assessments(assessment_id,enrollment_id,trainee_id,assessment_date)
      SELECT ${run.assessment},enrollment_id,trainee_id,CURDATE() FROM training_enrollments
      WHERE enrollment_number IN ('${run.id}-assess-enroll','${run.id}-invite-training');
    INSERT INTO assessment_results(trainee_assessment_id,trainee_id,maximum_score,obtained_score,score_percentage,
      assessment_outcome_id,result_declared_at)
      SELECT trainee_assessment_id,trainee_id,100,IF(trainee_id=@hire,93,87),IF(trainee_id=@hire,93,87),2,NOW()
      FROM trainee_assessments WHERE assessment_id=${run.assessment};
    INSERT INTO certifications(certificate_number,trainee_id,enrollment_id,course_id,program_id,assessment_result_id,
      issuing_body,issue_date,certificate_status_id,certificate_verification_status_id)
      SELECT CONCAT('${run.id}-match-cert-',e.trainee_id),e.trainee_id,e.enrollment_id,e.course_id,e.program_id,
        ar.assessment_result_id,'Fixture Skill Council',CURDATE(),1,1
      FROM training_enrollments e JOIN trainee_assessments ta USING(enrollment_id)
      JOIN assessment_results ar USING(trainee_assessment_id) WHERE ta.assessment_id=${run.assessment};
    SELECT @hire,@reject,@skill,(SELECT job_role_id FROM job_roles WHERE job_role_code='${run.id}-role');
  `).split('\t').map(Number);

  const employer = await login(request, run, 'employer');
  const secondTrainee = await login(request, run, 'recruitmentHire');
  const thirdTrainee = await login(request, run, 'recruitmentReject');
  const access = await login(request, run, 'trainee');
  await smoke.signIn('trainee', '/trainee/profile', run);
  const optIn = `${root}/open-to-work`;
  const preference = page.getByRole('checkbox', { name: 'Open to Work' });
  await expect(preference).not.toBeChecked();

  const create = async suffix => read(await request.post('/api/v1/employer/job-postings', {
    headers: employer,
    data: { title: `${run.id} ${suffix}`, description: 'Calibrate equipment and document results.', jobRoleId: role,
      educationLevelId: 2, districtId: run.district, engagementTypeId: 1, vacancies: 2,
      minimumPay: 18000, maximumPay: 22000, payFrequencyId: 1, skills: [{ skillId: skill, levelId: 2 }],
      customSkills: [{ name: custom, levelId: 2 }], rounds: [{ name: 'Technical interview', description: 'Discuss practical experience.' }] },
  }), 201);
  const vacancy = await create('invite vacancy');
  const alternate = await create('invite decline vacancy');
  const workspace = `${root}/employer/vacancies/${vacancy.id}`;
  const matches = async () => read(await request.get(`${workspace}/matches`, { headers: employer }));
  const invite = (trainee, posting = vacancy.id) => request.post(`${root}/employer/vacancies/${posting}/invitations/${trainee}`, { headers: employer });
  expect(await matches()).toEqual([]);
  const [changed] = await Promise.all([smoke.waitApi('PUT', optIn), preference.click()]);
  expect(await read(changed)).toEqual({ openToWork: true });
  await expect(preference).toBeChecked();
  await read(await request.put(optIn, { headers: secondTrainee, data: { openToWork: true } }));
  await read(await request.put(optIn, { headers: thirdTrainee, data: { openToWork: true } }));
  const ranked = await matches();
  expect(ranked.map(item => [item.traineeId, item.matchPercent, item.certificateCount, item.bestScore, item.assessedMatches]))
    .toEqual([[hire, 100, 1, 93, 0], [run.trainee, 100, 1, 87, 1]]);
  expect(ranked[1]).not.toHaveProperty('email');
  expect(ranked[1].employmentHistory).toEqual([expect.objectContaining({ employer: 'Smoke Solar Services', role: expect.any(String) })]);
  expect((await invite(reject)).status()).toBe(409);
  expect((await request.get(`${workspace}/matches`, { headers: access })).status()).toBe(403);

  sql(`UPDATE trainee_skills SET skill_level_id=2 WHERE trainee_id=${reject} AND skill_name=${quote(custom)};`);
  expect((await matches()).map(item => [item.traineeId, item.certificateCount])).toEqual([[hire, 1], [run.trainee, 1], [reject, 0]]);
  sql(`UPDATE trainees SET education_level_id=1 WHERE trainee_id=${reject};`);
  expect((await matches()).map(item => item.traineeId)).toEqual([hire, run.trainee]);

  await page.getByRole('button', { name: 'Sign Out', exact: true }).click();
  await smoke.signIn('employer', `/employer/vacancies/${vacancy.id}`, run);
  const shortlist = page.getByRole('region', { name: 'Matching trainees' });
  await shortlist.getByRole('button', { name: 'Show matching trainees' }).click();
  const candidate = shortlist.getByRole('listitem').filter({ has: page.getByRole('heading', { name: 'Asha Smoke' }) });
  await candidate.getByText('Employment history (1)', { exact: true }).click();
  await expect(candidate.getByText(/Smoke Solar Services/)).toBeVisible();
  await expect(page.getByText('There are no candidates in this list.')).toBeVisible();
  const [sent] = await Promise.all([smoke.waitApi('POST', `${workspace}/invitations/${run.trainee}`),
    candidate.getByRole('button', { name: 'Invite to apply' }).click()]);
  expect(sent.status()).toBe(204);
  expect((await invite(run.trainee)).status()).toBe(409);
  expect((await invite(run.trainee, alternate.id)).status()).toBe(204);

  const inbox = `${root}/invitations`;
  expect(await read(await request.get(inbox, { headers: secondTrainee }))).toEqual([]);
  const [declined, accepted] = await read(await request.get(inbox, { headers: access }));
  expect((await request.post(`${inbox}/${declined.id}/decline`, { headers: thirdTrainee })).status()).toBe(404);
  const apply = (posting, headers, application = {}) => request.post(`${root}/vacancies/${posting}/applications`, {
    headers, multipart: { application: { name: 'application.json', mimeType: 'application/json', buffer: Buffer.from(JSON.stringify(application)) } },
  });
  expect((await apply(vacancy.id, secondTrainee, { invitationId: accepted.id })).status()).toBe(404);
  expect((await apply(vacancy.id, secondTrainee)).status()).toBe(201);
  expect((await matches()).map(item => item.traineeId)).toEqual([run.trainee]);

  await page.getByRole('button', { name: 'Sign Out', exact: true }).click();
  await smoke.signIn('trainee', '/trainee/jobs?view=invitations', run);
  const declinedCard = page.getByRole('listitem').filter({ has: page.getByRole('heading', { name: alternate.title }) });
  await declinedCard.getByRole('button', { name: 'Decline invitation' }).click();
  await expect(declinedCard.getByText('Declined', { exact: true })).toBeVisible();
  const invitedCard = page.getByRole('listitem').filter({ has: page.getByRole('heading', { name: vacancy.title }) });
  await invitedCard.getByRole('button', { name: 'Review invitation and apply' }).click();
  const form = page.getByRole('dialog', { name: vacancy.title });
  await expect(form.getByText('Discuss practical experience.')).toBeVisible();
  await expect(form.getByLabel('Résumé (optional PDF, up to 5 MB)')).toBeVisible();
  await form.getByText('Employment history (1)', { exact: true }).click();
  await expect(form.getByText(/Smoke Solar Services/).last()).toBeVisible();
  const [submitted] = await Promise.all([smoke.waitApi('POST', `${root}/vacancies/${vacancy.id}/applications`),
    form.getByRole('button', { name: 'Submit application' }).click()]);
  const application = await read(submitted, 201);
  await expect(page.getByRole('heading', { name: vacancy.title })).toBeVisible();
  expect((await read(await request.get(inbox, { headers: access }))).map(item => item.status)).toEqual(['DECLINED', 'ACCEPTED']);
  expect(await matches()).toEqual([]);
  const employerView = await read(await request.get(workspace, { headers: employer }));
  expect(employerView.candidates.find(item => item.id === application)).toMatchObject({ status: 'APPLIED',
    employmentHistory: [expect.objectContaining({ employer: 'Smoke Solar Services' })] });
  await page.getByRole('button', { name: 'Job invitations' }).click();
  const appliedInvite = page.getByRole('listitem').filter({ has: page.getByRole('heading', { name: vacancy.title }) });
  await appliedInvite.getByRole('button', { name: 'View vacancy details' }).click();
  await expect(form.getByText('You already applied')).toBeVisible();

  await read(await request.put(optIn, { headers: access, data: { openToWork: false } }));
  const alternateWorkspace = `${root}/employer/vacancies/${alternate.id}`;
  expect((await read(await request.get(`${alternateWorkspace}/matches`, { headers: employer }))).map(item => item.traineeId)).not.toContain(run.trainee);
  sql(`UPDATE trainee_consents c JOIN ref_consent_type ct USING(consent_type_id) SET c.revoked_at=NOW()
    WHERE c.trainee_id=${run.trainee} AND ct.consent_code='EMPLOYER_SHARING';`);
  expect((await request.put(optIn, { headers: access, data: { openToWork: true } })).status()).toBe(403);
  const revoked = await read(await request.get(workspace, { headers: employer }));
  expect(revoked.candidates.find(item => item.id === application).employmentHistory).toEqual([]);
});
