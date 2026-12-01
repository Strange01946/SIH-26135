import { expect, test } from './support/browser.mjs';
import { sql } from './support/database.mjs';

const api = '/api/v1/recruitment';
const headersFor = token => ({ Authorization: 'Bearer ' + token });
const pdf = { name: 'recruitment.pdf', mimeType: 'application/pdf',
  buffer: Buffer.from('%PDF-1.4\n1 0 obj\n<< /Type /Catalog >>\nendobj\n%%EOF\n') };
const payload = input => ({ name: 'payload.json', mimeType: 'application/json', buffer: Buffer.from(JSON.stringify(input)) });

async function read(response, status = 200) {
  const body = await response.json();
  expect(response.status(), JSON.stringify(body)).toBe(status);
  return body.data;
}

async function credentials(request, run, role) {
  const login = await read(await request.post('/api/v1/auth/login', {
    data: { usernameOrEmail: run.users[role], password: run.password },
  }));
  return headersFor(login.accessToken);
}

test('recruitment from vacancy to round outcomes, accepted offer, joining and MIS', async ({ page, request, smoke }) => {
  test.setTimeout(115_000);
  const { run } = smoke;
  const [role, skill, enrollment, skillName] = sql(`
    INSERT INTO trainees(user_id,registration_number,first_name,gender_id,email,state_id,district_id,
      current_employment_status_id,profile_status_id,education_level_id)
    SELECT user_id,'${run.id}-recruit-hire','Neel Recruit',2,email,${run.state},${run.district},1,3,1
      FROM users WHERE username='${run.users.recruitmentHire}';
    SET @recruitHire=LAST_INSERT_ID();
    INSERT INTO trainees(user_id,registration_number,first_name,gender_id,email,state_id,district_id,
      current_employment_status_id,profile_status_id,education_level_id)
    SELECT user_id,'${run.id}-recruit-reject','Asha Recruit',1,email,${run.state},${run.district},1,3,1
      FROM users WHERE username='${run.users.recruitmentReject}';
    SET @recruitReject=LAST_INSERT_ID();
    INSERT INTO trainee_consents(trainee_id,consent_type_id,consent_status_id,purpose,policy_version,granted_at)
      SELECT t.trainee_id,c.consent_type_id,1,'Recruitment smoke','1.0',NOW()
      FROM trainees t CROSS JOIN ref_consent_type c
      WHERE t.trainee_id IN (@recruitHire,@recruitReject) AND c.consent_code IN ('EMPLOYER_SHARING','DATA_PROCESSING');
    INSERT INTO training_enrollments(enrollment_number,trainee_id,course_id,provider_id,center_id,batch_id,program_id,
      enrollment_status_id,enrollment_date,start_date,actual_completion_date)
    SELECT '${run.id}-rec-completed',@recruitHire,course_id,provider_id,center_id,batch_id,program_id,3,start_date,start_date,end_date
    FROM training_batches WHERE batch_code='${run.id}-assess-batch';
    SELECT (SELECT job_role_id FROM job_roles WHERE job_role_code='${run.id}-role'),
      (SELECT skill_id FROM skills WHERE deleted_at IS NULL AND lifecycle_status_id=1 ORDER BY skill_id LIMIT 1),
      LAST_INSERT_ID(),
      (SELECT skill_name FROM skills WHERE deleted_at IS NULL AND lifecycle_status_id=1 ORDER BY skill_id LIMIT 1);
  `).split('\t');
  const title = `${run.id} recruitment vacancy`;
  const wage = 25250;
  let headers = headersFor((await smoke.signIn('employer', '/employer/vacancies')).accessToken);
  const basic = { title, description: 'Build Java backend services.', jobRoleId: Number(role), engagementTypeId: 1, districtId: run.district,
    vacancies: 1, minimumPay: 22000, maximumPay: 27000, payFrequencyId: 1, skills: [{ skillId: Number(skill), levelId: 1 }],
    degreeName: 'B.Sc. Computer Science', rounds: [{ name: 'Screening', description: 'Review submitted information.' },
      { name: 'Technical interview', description: 'Discuss Java backend work.' }] };
  expect((await request.post('/api/v1/employer/job-postings', {
    headers, data: { ...basic, educationLevelId: 2 },
  })).status()).toBe(400);
  await page.getByRole('button', { name: 'New vacancy' }).click();
  const vacancyForm = page.getByRole('dialog', { name: 'Publish a job vacancy' });
  await vacancyForm.getByLabel('Vacancy title').fill(title);
  await vacancyForm.getByLabel('Job role', { exact: true }).selectOption(role);
  await vacancyForm.getByLabel('Engagement type').selectOption('1');
  const qualifications = vacancyForm.getByLabel('Required qualification');
  await expect(qualifications.getByRole('option', { name: 'Secondary (10th)', exact: true })).toHaveCount(1);
  await expect(qualifications.getByRole('option', { name: 'Higher secondary (12th)', exact: true })).toHaveCount(1);
  await expect(qualifications.getByRole('option', { name: 'Graduate', exact: true })).toHaveCount(1);
  await expect(qualifications.getByRole('option', { name: /NSQF/i })).toHaveCount(0);
  await vacancyForm.getByRole('radio', { name: 'Specific degree' }).check();
  await expect(vacancyForm.getByLabel('Required qualification')).toHaveCount(0);
  await vacancyForm.getByLabel('Degree name').fill(basic.degreeName);
  await vacancyForm.getByLabel('Work district').selectOption(String(run.district));
  await vacancyForm.getByLabel('Pay frequency').selectOption('1');
  await vacancyForm.getByLabel('Minimum pay (INR)').fill('22000');
  await vacancyForm.getByLabel('Maximum pay (INR)').fill('27000');
  await vacancyForm.getByLabel('Job description').fill(basic.description);
  await vacancyForm.getByLabel('Search skills by name or code').fill(skillName);
  await vacancyForm.getByLabel('Skill', { exact: true }).selectOption(skill);
  await vacancyForm.getByLabel('Skill level', { exact: true }).selectOption('1');
  await vacancyForm.getByRole('button', { name: 'Add skill' }).click();
  await vacancyForm.getByLabel('Round 1 name').fill(basic.rounds[0].name);
  await vacancyForm.getByLabel('Round 1 description').fill(basic.rounds[0].description);
  await vacancyForm.getByRole('button', { name: 'Add round' }).click();
  await vacancyForm.getByLabel('Round 2 name').fill(basic.rounds[1].name);
  await vacancyForm.getByLabel('Round 2 description').fill(basic.rounds[1].description);
  const [posted] = await Promise.all([smoke.waitApi('POST', '/api/v1/employer/job-postings'),
    vacancyForm.getByRole('button', { name: 'Publish vacancy' }).click()]);
  const job = await read(posted, 201);
  expect(job.recruitmentManaged).toBe(true);
  const employer = `${api}/employer/vacancies/${job.id}`;
  const trainee = `${api}/vacancies/${job.id}/applications`;
  await page.getByRole('listitem').filter({ hasText: title }).getByRole('link', { name: 'Manage recruitment' }).click();
  await expect(page.getByText('There are no candidates in this list.')).toBeVisible();
  await page.getByRole('button', { name: 'Sign Out', exact: true }).click();
  await smoke.signIn('recruitmentHire', '/trainee/jobs');
  await page.getByRole('searchbox').fill(title);
  const card = page.getByRole('listitem').filter({ hasText: title });
  await card.getByRole('button', { name: 'View vacancy and apply' }).click();
  const apply = page.getByRole('dialog', { name: title });
  await expect(apply.getByText('B.Sc. Computer Science')).toBeVisible();
  await expect(apply.getByText('Discuss Java backend work.')).toBeVisible();
  await apply.getByLabel('Your degree name').fill('BSc in Computer Science');
  await apply.getByLabel('Résumé (optional PDF, up to 5 MB)').setInputFiles(pdf);
  const [created] = await Promise.all([smoke.waitApi('POST', trainee), apply.getByRole('button', { name: 'Submit application' }).click()]);
  const selected = await read(created, 201);
  await expect(page.getByRole('heading', { name: title })).toBeVisible();

  const other = await credentials(request, run, 'recruitmentReject');
  const rejected = await read(await request.post(trainee, {
    headers: other, multipart: { application: payload({ degreeName: 'Bachelors in Economics' }) },
  }), 201);
  expect((await request.post(trainee, { headers: other, multipart: { application: payload({ degreeName: 'Bachelors in Economics' }) } })).status()).toBe(409);

  headers = await credentials(request, run, 'employer');
  expect((await request.get('/api/v1/job-applications', { headers, params: { jobPostingId: job.id } })).status()).toBe(403);
  const start = await request.post(employer + '/advance?round=0', { headers });
  expect(start.status(), await start.text()).toBe(204);
  expect((await request.post(employer + '/advance?round=1', { headers })).status()).toBe(409);
  const downloaded = await request.get(employer + `/applications/${selected}/resume`, { headers });
  expect(downloaded.status()).toBe(200);
  expect(await downloaded.body()).toEqual(pdf.buffer);
  const save = async (candidate, round, outcome, message) => {
    const response = await request.put(employer + `/applications/${candidate}/rounds/${round}`, { headers, data: { outcome, message } });
    expect(response.status(), await response.text()).toBe(204);
  };
  await save(rejected, 1, 'REJECTED', 'The education requirement did not match.');
  await save(selected, 1, 'PASSED', 'Proceed to the next round.');
  expect((await request.post(employer + '/advance?round=1', { headers })).status()).toBe(204);
  expect((await read(await request.get(employer, { headers }))).candidates.map(item => item.id)).toEqual([selected]);
  expect((await read(await request.get(employer + '?round=1', { headers }))).candidates.map(item => item.id)).toContain(rejected);
  await save(selected, 2, 'PASSED', 'Selected for an offer.');
  expect((await request.post(employer + '/advance?round=2', { headers })).status()).toBe(204);
  const expectedJoining = sql("SELECT DATE_FORMAT(CURDATE()+INTERVAL 2 DAY,'%Y-%m-%d')");
  await page.getByRole('button', { name: 'Sign Out', exact: true }).click();
  await smoke.signIn('employer', `/employer/vacancies/${job.id}`);
  const candidateCard = page.getByRole('listitem').filter({ has: page.getByRole('heading', { name: 'Neel Recruit' }) });
  await candidateCard.getByRole('button', { name: 'Make offer' }).click();
  const offerForm = page.getByRole('dialog', { name: 'Send offer letter' });
  await offerForm.getByLabel('Starting pay (INR)').fill(String(wage));
  await offerForm.getByLabel('Pay frequency').selectOption('1');
  await offerForm.getByLabel('Expected joining date').fill(expectedJoining);
  await offerForm.getByLabel('Acceptance deadline (IST)').fill(new Date(Date.now() + (60 + 330) * 60_000).toISOString().slice(0, 16));
  await offerForm.getByLabel('Offer letter (PDF, up to 5 MB)').setInputFiles(pdf);
  await offerForm.getByLabel('Message to trainee (optional)').fill('Welcome to the team.');
  const [sent] = await Promise.all([smoke.waitApi('POST', employer + `/applications/${selected}/offer`),
    offerForm.getByRole('button', { name: 'Send offer' }).click()]);
  expect(sent.status(), await sent.text()).toBe(204);
  await expect(candidateCard.getByText('Offered', { exact: true })).toBeVisible();
  const forbidden = await request.get(trainee + `/${selected}/letter`, { headers: await credentials(request, run, 'recruitmentReject') });
  expect(forbidden.status()).toBe(404);

  await page.getByRole('button', { name: 'Sign Out', exact: true }).click();
  await smoke.signIn('recruitmentHire', '/trainee/jobs?view=applications');
  await expect(page.getByText('Welcome to the team.')).toBeVisible();
  const download = page.waitForEvent('download');
  await page.getByRole('button', { name: 'Download offer letter' }).click();
  expect((await download).suggestedFilename()).toBe(pdf.name);
  await page.getByRole('button', { name: 'Accept offer' }).click();
  await expect(page.getByText('Offer accepted', { exact: true })).toBeVisible();
  await page.getByRole('link', { name: 'View in Career Journey' }).click();
  const history = page.getByRole('region', { name: 'Employment history' });
  const pending = 'Offer accepted · Joining pending';
  await expect(history.getByText(pending, { exact: true })).toBeVisible();
  await expect(history.getByText(title, { exact: true })).toBeVisible();
  await expect(history.getByText('Offered pay', { exact: true })).toBeVisible();
  await expect(history.getByText('There are no employment records linked to your profile.')).toHaveCount(0);
  const traineeNav = page.getByRole('navigation', { name: 'Trainee Portal Navigation' });
  await traineeNav.getByRole('link', { name: 'Overview', exact: true }).click();
  await expect(page.getByRole('region', { name: 'Post-Training Placement & Longitudinal Career Outcome' }).getByText(pending)).toBeVisible();
  await traineeNav.getByRole('link', { name: 'My Profile', exact: true }).click();
  await expect(page.getByText(pending, { exact: true })).toBeVisible();
  await page.getByRole('link', { name: 'View offer details' }).click();
  await expect(page.getByText('Offer accepted', { exact: true })).toBeVisible();
  await page.getByRole('link', { name: 'View in Career Journey' }).click();
  await expect(history.getByText(pending, { exact: true })).toBeVisible();
  const mis = async () => read(await request.get('/api/v1/dashboards/mis/recruitment', {
    headers: await credentials(request, run, 'admin'), params: { districtId: run.district },
  }));
  const beforeJoining = await mis();
  expect(beforeJoining).toMatchObject({ applications: 2, offers: 1, accepted: 1, joined: 0 });

  const employmentHistory = '/api/v1/trainees/me/employment-history';
  const [actualJoining, previousStart, previousEnd] = sql(`
    SELECT CURDATE(), CURDATE()-INTERVAL 2 DAY, CURDATE()-INTERVAL 1 DAY;
  `).split('\t');
  const previousEmployment = await read(await request.post(employmentHistory, {
    headers: await credentials(request, run, 'recruitmentHire'),
    data: { jobTitle: 'Earlier wage job', startDate: previousStart, pay: 18000, payFrequencyId: 1 },
  }));
  const joinPath = employer + `/applications/${selected}/join`;
  headers = await credentials(request, run, 'employer');
  const conflict = await request.post(joinPath, { headers, data: { actualJoining } });
  expect(conflict.status()).toBe(409);
  expect(await conflict.json()).toMatchObject({
    code: 'RECRUITMENT_ACTIVE_SELF_REPORT',
    message: 'The trainee has an active self-reported job that differs from this joining.',
  });
  expect(sql(`
    SELECT status,employment_id FROM recruitment_applications WHERE job_application_id=${selected};
    SELECT COUNT(*) FROM placement_records WHERE job_application_id=${selected};
  `)).toBe('OFFER_ACCEPTED\tNULL\n0');

  await page.reload();
  await history.getByRole('listitem').filter({ hasText: 'Earlier wage job' })
    .getByRole('button', { name: 'Edit employment', exact: true }).click();
  const editEmployment = page.getByRole('dialog', { name: 'Edit employment' });
  await editEmployment.getByLabel('Last working day (optional)').fill(previousEnd);
  const [saved] = await Promise.all([smoke.waitApi('PUT', employmentHistory + '/' + previousEmployment),
    editEmployment.getByRole('button', { name: 'Save employment' }).click()]);
  expect(saved.status(), await saved.text()).toBe(200);
  await expect(editEmployment).toHaveCount(0);

  headers = await credentials(request, run, 'employer');
  const currentEmployer = await read(await request.get('/api/v1/employer/reference-data', { headers }));
  const hireHeaders = await credentials(request, run, 'recruitmentHire');
  const sameEmployment = await read(await request.post(employmentHistory, {
    headers: hireHeaders,
    data: { jobTitle: job.jobRole, employerName: currentEmployer.employerName,
      startDate: actualJoining, pay: 22000, payFrequencyId: 1 },
  }));
  const documentsPath = '/api/v1/trainees/me/documents';
  const payProof = async () => (await read(await request.get(documentsPath, { headers: hireHeaders }))).checklist.find(item => item.slot === 'PAYSLIP');
  const prior = await payProof();
  const submittedProof = await read(await request.post(documentsPath, { headers: hireHeaders,
    multipart: { submission: payload({ slot: 'PAYSLIP', proofContext: prior.proofContext }), file: pdf },
  }), 201);
  const joined = await request.post(joinPath, { headers, data: { actualJoining } });
  expect(joined.status(), await joined.text()).toBe(204);
  const currentProof = await payProof();
  expect(currentProof.proofContext).not.toBe(prior.proofContext);
  expect(currentProof.document).toBeFalsy();
  expect((await read(await request.get(documentsPath, { headers: hireHeaders }))).previousStatusProofs.map(item => item.id)).toContain(submittedProof);
  expect(sql(`SELECT employment_id FROM recruitment_applications WHERE job_application_id=${selected}`))
    .toBe(String(sameEmployment));
  await expect(history.getByText('Employer-confirmed', { exact: true })).toBeVisible({ timeout: 25_000 });
  await expect(history.getByText(pending, { exact: true })).toHaveCount(0);
  await traineeNav.getByRole('link', { name: 'Jobs and applications', exact: true }).click();
  await page.getByRole('button', { name: 'My applications', exact: true }).click();
  await expect(page.getByText('Joined', { exact: true })).toBeVisible();
  await page.getByLabel('Related completed training (optional)').selectOption(String(enrollment));
  await page.getByRole('button', { name: 'Link training' }).click();
  await expect(page.getByText('Completed training linked')).toBeVisible();
  await page.getByRole('link', { name: 'View in Career Journey' }).click();
  await expect(history.getByText('Employer-confirmed', { exact: true })).toBeVisible();
  await expect(history.getByText(pending, { exact: true })).toHaveCount(0);
  expect(await mis()).toMatchObject({ accepted: 1, joined: 1 });
  expect(sql(`
    SELECT COUNT(*) FROM employment_records e JOIN placement_records p USING(placement_id)
    JOIN salary_history s USING(employment_id) WHERE p.job_application_id=${selected} AND e.enrollment_id=${enrollment}
    AND e.starting_salary=${wage} AND s.salary_amount=${wage};
  `)).toBe('1');
  expect(sql(`SELECT has_joined_placement_flag FROM vw_enrollment_outcome_fact WHERE enrollment_id=${enrollment}`)).toBe('1');
  const districtHeaders = await credentials(request, run, 'district');
  const districtReport = await read(await request.get('/api/v1/dashboards/mis/recruitment', { headers: districtHeaders }));
  expect(districtReport).toMatchObject({ applications: 2, joined: 1 });
  const outsideDistrict = sql(`SELECT MIN(district_id) FROM districts WHERE district_id<>${run.district}`);
  expect((await request.get('/api/v1/dashboards/mis/recruitment', {
    headers: districtHeaders, params: { districtId: outsideDistrict },
  })).status()).toBe(403);

  headers = await credentials(request, run, 'employer');
  const activeJobs = await read(await request.get('/api/v1/employer/employments', { headers }));
  const matched = activeJobs.content.find(job => job.candidate === 'Neel Recruit');
  expect(matched).toMatchObject({ latestPay: wage, canUpdate: true });
  const existing = activeJobs.content.find(job => job.candidate === 'Asha Smoke');
  const employed = '/api/v1/employer/employments/' + matched.id;
  const [workState, workDistrict, workLocation] = sql(`
    SELECT s.state_id,d.district_id,CONCAT(d.district_name,', ',s.state_name)
    FROM districts d JOIN states s USING(state_id)
    WHERE s.state_id<>${run.state} AND s.deleted_at IS NULL AND d.deleted_at IS NULL
      AND s.lifecycle_status_id=1 AND d.lifecycle_status_id=1 ORDER BY s.state_id,d.district_id LIMIT 1
  `).split('\t');
  const restricted = await read(await request.get('/api/v1/employer/employments/' + existing.id + '/trainee', { headers }));
  expect(restricted.sharingEnabled).toBe(false);
  expect(restricted.email ?? null).toBeNull();
  expect((await request.get(employed + '/trainee', { headers: await credentials(request, run, 'recruitmentReject') })).status()).toBe(403);
  expect((await request.post(employed + '/changes', { headers, data: {
    type: 'LOCATION_CHANGE', effectiveDate: actualJoining, stateId: run.state, districtId: Number(workDistrict),
  } })).status()).toBe(400);

  await page.getByRole('button', { name: 'Sign Out', exact: true }).click();
  await smoke.signIn('employer', '/employer/employments');
  const employee = page.getByRole('listitem').filter({ has: page.getByRole('heading', { name: 'Neel Recruit', exact: true }) });
  await employee.getByRole('button', { name: 'View trainee details' }).click();
  const details = page.getByRole('dialog', { name: 'Trainee details' });
  await expect(details.getByText(run.id + '-recruit-hire')).toBeVisible();
  await expect(details.getByText('Below secondary')).toBeVisible();
  await expect(details.getByText(run.users.recruitmentHire + '@example.invalid')).toBeVisible();
  await details.getByRole('button', { name: 'Close dialog' }).click();

  await employee.getByRole('button', { name: 'Change job role' }).click();
  const changeRole = page.getByRole('dialog', { name: 'Change job role' });
  const choice = changeRole.getByLabel('Change type');
  await expect(choice.getByRole('option', { name: 'Demotion' })).toHaveCount(1);
  await expect(choice.getByRole('option', { name: 'Other role change' })).toHaveCount(1);
  await choice.selectOption('PROMOTION');
  const customTitle = 'Regional Support Lead ' + run.id;
  const promotionMessage = 'You will lead onboarding for the support team.';
  await changeRole.getByLabel('New job title').fill(customTitle);
  await changeRole.getByLabel('Message to trainee (optional)').fill(promotionMessage);
  const [promotion] = await Promise.all([smoke.waitApi('POST', employed + '/changes'),
    changeRole.getByRole('button', { name: 'Save change' }).click()]);
  expect(promotion.status(), await promotion.text()).toBe(204);
  await expect(employee.getByText(customTitle, { exact: false })).toBeVisible();

  await employee.getByRole('button', { name: 'Change work location' }).click();
  const changeLocation = page.getByRole('dialog', { name: 'Change work location' });
  const transferMessage = 'Please report to the new work district.';
  await changeLocation.getByLabel(/State or union territory/).selectOption(workState);
  await changeLocation.getByLabel(/District/).selectOption(workDistrict);
  await changeLocation.getByLabel('Message to trainee (optional)').fill(transferMessage);
  const [transfer] = await Promise.all([smoke.waitApi('POST', employed + '/changes'),
    changeLocation.getByRole('button', { name: 'Save change' }).click()]);
  expect(transfer.status(), await transfer.text()).toBe(204);
  await expect(employee.getByText(workLocation, { exact: true })).toBeVisible();

  await page.getByRole('button', { name: 'Sign Out', exact: true }).click();
  await smoke.signIn('recruitmentHire', '/trainee/journey');
  const updates = history.getByRole('list', { name: 'Employer updates' });
  await expect(updates.getByText('Promotion', { exact: true })).toBeVisible();
  await expect(updates.getByText(customTitle, { exact: true })).toBeVisible();
  await expect(updates.getByText(promotionMessage, { exact: true })).toBeVisible();
  await expect(updates.getByText(workLocation, { exact: true })).toBeVisible();
  await expect(updates.getByText(transferMessage, { exact: true })).toBeVisible();
  expect(sql(`
    SELECT e.job_role_id=p.job_role_id,e.work_state_id,e.work_district_id FROM employment_records e
    JOIN placement_records p USING(placement_id) WHERE e.employment_id=${matched.id}
  `)).toBe(`1\t${workState}\t${workDistrict}`);

  headers = await credentials(request, run, 'employer');
  const payChange = await request.post(`/api/v1/employer/employments/${existing.id}/pay`, {
    headers, data: { effectiveFrom: actualJoining, pay: 33750, payFrequencyId: 1 },
  });
  expect(payChange.status(), await payChange.text()).toBe(204);
  expect((await read(await request.get('/api/v1/employer/employments', { headers }))).content
    .find(job => job.id === existing.id)?.latestPay).toBe(33750);
  const references = await read(await request.get('/api/v1/employer/reference-data', { headers }));
  const exited = await request.post(`/api/v1/employer/employments/${matched.id}/exit`, {
    headers, data: { date: actualJoining, reasonId: references.exitReasons[0].id, separationNatureId: references.separationNatures[0].id },
  });
  expect(exited.status(), await exited.text()).toBe(204);
  expect(sql(`SELECT COUNT(*) FROM trainee_unemployment_events WHERE preceding_employment_id=${matched.id} AND is_current=1;`)).toBe('1');

  headers = await credentials(request, run, 'employer');
  const { degreeName, ...withQualification } = basic;
  const competition = await read(await request.post('/api/v1/employer/job-postings', {
    headers, data: { ...withQualification, title: `${run.id} recruitment offers`, educationLevelId: 2, rounds: basic.rounds.slice(0, 1) },
  }), 201);
  expect(competition.qualification).toBe('Secondary (10th)');
  expect(sql(`SELECT r.education_level_id,p.qualification_level_id FROM job_recruitments r
    JOIN job_postings p USING (job_posting_id) WHERE p.job_posting_id=${competition.id}`)).toBe('2\tNULL');
  const traineeJobs = await read(await request.get(`${api}/vacancies`, {
    headers: await credentials(request, run, 'recruitmentHire'), params: { search: competition.title },
  }));
  expect(traineeJobs.content.find(posting => posting.id === competition.id)?.qualification).toBe('Secondary (10th)');
  const competitionPath = `${api}/employer/vacancies/${competition.id}`;
  const candidates = [];
  for (const role of ['recruitmentHire', 'recruitmentReject']) {
    candidates.push(await read(await request.post(`${api}/vacancies/${competition.id}/applications`, {
      headers: await credentials(request, run, role), multipart: { application: payload({}) },
    }), 201));
  }
  expect((await request.post(competitionPath + '/advance?round=0', { headers })).status()).toBe(204);
  for (const id of candidates) {
    expect((await request.put(competitionPath + `/applications/${id}/rounds/1`, {
      headers, data: { outcome: 'PASSED' },
    })).status()).toBe(204);
  }
  expect((await request.post(competitionPath + '/advance?round=1', { headers })).status()).toBe(204);
  const issue = id => request.post(competitionPath + `/applications/${id}/offer`, {
    headers, multipart: { offer: payload({ expectedJoining, pay: wage, payFrequencyId: 1,
      deadline: new Date(Date.now() + 3_600_000).toISOString() }), letter: pdf },
  });
  const outcomes = await Promise.all(candidates.map(issue));
  expect(outcomes.map(response => response.status()).sort()).toEqual([204, 409]);
  const winner = outcomes.findIndex(response => response.status() === 204);
  sql(`UPDATE job_recruitment_offers SET deadline_utc=UTC_TIMESTAMP()-INTERVAL 1 SECOND WHERE job_application_id=${candidates[winner]}`);
  const expiredApplicant = await credentials(request, run, ['recruitmentHire', 'recruitmentReject'][winner]);
  expect((await request.post(`${api}/vacancies/${competition.id}/applications/${candidates[winner]}/response`, {
    headers: expiredApplicant, data: { decision: 'ACCEPT' },
  })).status()).toBe(409);
  expect((await issue(candidates[1 - winner])).status()).toBe(204);
});
