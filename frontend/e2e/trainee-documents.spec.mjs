import { randomBytes } from 'node:crypto';
import { expect, test as liveTest } from './support/browser.mjs';
import { sql } from './support/database.mjs';
import { cleanFixtures, seedFixtures } from './support/fixtures.mjs';

const own = '/api/v1/trainees/me/documents';
const review = '/api/v1/admin/trainee-documents';
const employmentPath = '/api/v1/trainees/me/employment-history';
const careerUpdatePath = '/api/v1/trainees/me/followup-surveys/career-update';
const docsPage = '/trainee/documents';
const pdf = { name: 'synthetic-document.pdf', mimeType: 'application/pdf',
  buffer: Buffer.from('%PDF-1.4\n1 0 obj\n<< /Type /Catalog >>\nendobj\n%%EOF\n') };
const png = { name: 'synthetic-placeholder.png', mimeType: 'image/png', buffer: Buffer.from(
  'iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAQAAAC1HAwCAAAAC0lEQVR42mP8/x8AAwMCAO+jr1sAAAAASUVORK5CYII=', 'base64') };
const submission = (details, file = pdf) => ({ file,
  submission: { name: 'submission.json', mimeType: 'application/json', buffer: Buffer.from(JSON.stringify(details)) } });

const test = liveTest.extend({
  documentsFixture: async ({}, use) => {
    const id = 'p314_' + randomBytes(5).toString('hex');
    try {
      const run = seedFixtures(id);
      sql(`UPDATE trainees SET pincode='110001',current_employment_status_id=1 WHERE trainee_id=${run.trainee};
        UPDATE employment_records SET is_current=0 WHERE trainee_id=${run.trainee};`);
      await use(run);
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
  const result = await read(await request.post('/api/v1/auth/login', { data: {
    usernameOrEmail: run.users[role], password: run.password,
  } }));
  return { Authorization: 'Bearer ' + result.accessToken };
}

const upload = (request, headers, details, file) => request.post(own, { headers, multipart: submission(details, file) });
const certify = (request, headers, id, version = 1, masked = false) => request.post(`${review}/${id}/verdict`, {
  headers, data: { version, status: 'VERIFIED', masked },
});
const checklist = (request, headers) => request.get(own, { headers }).then(res => read(res));
const educationSlots = payload => payload.checklist.filter(item => item.education).map(item => item.slot);

test('checklist uploads enforce one identity proof, ownership and district or state review with a versioned replacement',
  async ({ page, request, smoke, documentsFixture: run }) => {
    test.setTimeout(90_000);
    sql(`UPDATE trainees SET education_level_id=(SELECT education_level_id FROM ref_education_level WHERE education_code='SECONDARY')
      WHERE trainee_id=${run.trainee};
      UPDATE trainees SET user_id=(SELECT user_id FROM users WHERE username='${run.users.trainee2}') WHERE trainee_id=${run.prospect};`);
    const [sameState, otherState, otherDistrict] = sql(`SELECT
      (SELECT district_id FROM districts WHERE deleted_at IS NULL AND lifecycle_status_id=1
        AND state_id=${run.state} AND district_id<>${run.district} ORDER BY district_id LIMIT 1),
      state_id,district_id FROM districts WHERE deleted_at IS NULL AND lifecycle_status_id=1 AND state_id<>${run.state}
        ORDER BY district_id LIMIT 1;`).split('\t').map(Number);
    expect([sameState, otherState, otherDistrict].every(Number.isSafeInteger)).toBe(true);
    const signOut = () => page.getByRole('button', { name: 'Sign Out', exact: true }).click();
    const queue = (headers, search) => request.get(review, { headers, params: { search } });

    await smoke.signIn('trainee', docsPage, run);
    await expect(page.getByRole('heading', { name: 'My Documents' })).toBeVisible();
    await expect(page.getByRole('heading', { name: 'Class 10 marksheet' })).toBeVisible();
    await expect(page.getByRole('heading', { name: 'Class 12 marksheet' })).toHaveCount(0);
    await expect(page.getByRole('button', { name: 'Upload PAN card' })).toBeVisible();
    await expect(page.getByText('0 of 3 required documents verified')).toBeVisible();
    await page.getByRole('button', { name: 'Upload Identity proof', exact: true }).click();
    const form = page.getByRole('dialog', { name: 'Upload Identity proof' });
    const choices = form.getByLabel('Choose one identity proof');
    expect((await choices.getByRole('option').allTextContents()).map(text => text.trim())).toEqual([
      'Select identity proof', 'Masked Aadhaar', 'Passport', 'Voter ID', 'Driving licence',
    ]);
    await choices.selectOption('AADHAAR');
    await form.getByRole('checkbox', { name: /last four Aadhaar digits/ }).check();
    await form.getByLabel(/Document file/).setInputFiles(png);
    const [uploaded] = await Promise.all([smoke.waitApi('POST', own), form.getByRole('button', { name: 'Submit for review' }).click()]);
    const { data: id } = await uploaded.json();
    expect(uploaded.status()).toBe(201);
    await expect(page.getByText('Pending review', { exact: true })).toBeVisible();
    expect(sql(`SELECT LOCATE(UNHEX('89504E470D0A1A0A'),encrypted_file)=0 FROM trainee_documents WHERE document_id=${id};`)).toBe('1');

    const owner = await login(request, run, 'trainee');
    expect((await upload(request, owner, { slot: 'IDENTITY', identityProof: 'PASSPORT' })).status()).toBe(409);
    expect((await upload(request, owner, { slot: 'CLASS_12' })).status()).toBe(400);
    expect((await upload(request, owner, { slot: 'BANK_CREDIT', masked: true })).status()).toBe(400);
    const employer = await login(request, run, 'employer');
    expect((await request.get(review, { headers: employer })).status()).toBe(403);
    expect((await request.get(`${own}/${id}/file`)).status()).toBe(401);
    const second = await login(request, run, 'trainee2');
    expect((await request.get(`${own}/${id}/file`, { headers: second })).status()).toBe(404);
    expect((await upload(request, second, { slot: 'IDENTITY', identityProof: 'PAN' })).status()).toBe(400);
    expect((await upload(request, second, { slot: 'IDENTITY', proofType: 'PAN' })).status()).toBe(400);
    expect((await upload(request, second, { slot: 'IDENTITY', identityProof: 'AADHAAR' })).status()).toBe(400);
    const anotherId = await read(await upload(request, second, { slot: 'IDENTITY', identityProof: 'PASSPORT' }), 201);
    const rejectedFile = { name: 'plain.pdf', mimeType: 'application/pdf', buffer: Buffer.from('plain text') };
    expect((await upload(request, second, { slot: 'PAN' }, rejectedFile)).status()).toBe(400);

    sql(`UPDATE trainees SET district_id=${sameState} WHERE trainee_id=${run.prospect};`);
    const district = await login(request, run, 'district');
    const state = await login(request, run, 'stateadmin');
    expect((await read(await queue(district, run.enrollmentCandidate))).content).toHaveLength(0);
    expect((await read(await queue(state, run.enrollmentCandidate))).content).toHaveLength(1);
    expect((await request.get(`${review}/${anotherId}/file`, { headers: district })).status()).toBe(404);
    expect((await certify(request, district, anotherId)).status()).toBe(404);
    sql(`UPDATE trainees SET state_id=${otherState},district_id=${otherDistrict} WHERE trainee_id=${run.prospect};`);
    expect((await read(await queue(state, run.enrollmentCandidate))).content).toHaveLength(0);
    expect((await request.get(`${review}/${anotherId}/file`, { headers: state })).status()).toBe(404);
    expect((await certify(request, state, anotherId)).status()).toBe(404);
    const admin = await login(request, run, 'admin');
    expect((await read(await queue(admin, run.enrollmentCandidate))).content).toHaveLength(1);
    const downloaded = await request.get(`${review}/${anotherId}/file`, { headers: admin });
    expect(downloaded.status()).toBe(200);
    expect(downloaded.headers()['cache-control']).toContain('no-store');
    expect(await downloaded.body()).toEqual(pdf.buffer);
    expect((await certify(request, admin, id)).status()).toBe(400);

    await signOut();
    await smoke.signIn('district', '/admin/trainee-documents', run);
    await page.getByRole('searchbox').fill(run.candidateCode);
    const row = page.getByRole('listitem').filter({ hasText: run.candidateCode });
    await expect(row).toContainText('Identity proof · Masked Aadhaar');
    await row.getByRole('button', { name: 'Review document' }).click();
    const decision = page.getByRole('dialog', { name: 'Review trainee document' });
    await decision.getByLabel('Decision').selectOption('REJECTED');
    await decision.getByLabel('Reason for rejection').fill('Upload a clearer copy of your identity proof.');
    const [rejected] = await Promise.all([smoke.waitApi('POST', `${review}/${id}/verdict`),
      decision.getByRole('button', { name: 'Save decision' }).click()]);
    expect(rejected.status()).toBe(204);
    await expect(row).toHaveCount(0);
    await signOut();
    await smoke.signIn('trainee', docsPage, run);
    await expect(page.getByText('Upload a clearer copy of your identity proof.', { exact: false })).toBeVisible();
    await page.getByRole('button', { name: 'Re-upload Identity proof', exact: true }).click();
    const replace = page.getByRole('dialog', { name: 'Re-upload Identity proof' });
    await replace.getByLabel('Choose one identity proof').selectOption('DRIVING_LICENSE');
    await replace.getByLabel(/Document file/).setInputFiles(pdf);
    const [replaced] = await Promise.all([smoke.waitApi('POST', `${own}/${id}/replacement`),
      replace.getByRole('button', { name: 'Submit for review' }).click()]);
    expect(replaced.status()).toBe(204);
    const reviewer = await login(request, run, 'stateadmin');
    expect((await certify(request, reviewer, id)).status()).toBe(409);
    expect((await certify(request, reviewer, id, 2)).status()).toBe(204);
    await page.reload();
    await expect(page.getByText('1 of 3 required documents verified')).toBeVisible();
    await expect(page.getByRole('img', { name: 'Required documents verified' })).toHaveCount(0);
  });

test('profile levels and current employment update the required documents and public tick', async ({ page, request, smoke, documentsFixture: run }) => {
  test.setTimeout(95_000);
  const current = async () => checklist(request, await login(request, run, 'trainee'));
  const required = async () => (await current()).checklist.filter(item => item.applicability === 'REQUIRED').map(item => item.slot);
  const verify = async (slot, options = {}) => {
    const owner = await login(request, run, 'trainee');
    const id = await read(await upload(request, owner, { slot, ...options }), 201);
    const reviewer = await login(request, run, 'admin');
    expect((await certify(request, reviewer, id, 1, options.masked)).status()).toBe(204);
    return id;
  };
  const changeEducation = async label => {
    await page.goto('/trainee/profile');
    await page.getByLabel('Education level').selectOption({ label });
    const [saved] = await Promise.all([smoke.waitApi('PUT', '/api/v1/trainees/me/profile'),
      page.getByRole('button', { name: 'Save profile' }).click()]);
    const data = (await saved.json()).data;
    expect(saved.status()).toBe(200);
    return data.profile.documentsVerified;
  };

  await smoke.signIn('trainee', docsPage, run);
  await expect(page.getByText('Set your highest completed education', { exact: false })).toBeVisible();
  expect(await required()).toEqual(['IDENTITY', 'PAN']);
  await verify('IDENTITY', { identityProof: 'VOTER_ID' });
  expect((await current()).documentsVerified).toBe(false);
  expect(await changeEducation('Secondary (10th)')).toBe(false);
  expect(educationSlots(await current())).toEqual(['CLASS_10']);
  await verify('CLASS_10');
  const owner = await login(request, run, 'trainee');
  const { token } = await read(await request.put('/api/v1/trainees/me/profile-share', { headers: owner,
    data: { skillKeys: [], location: 'HIDDEN', openToWork: false } }));
  const publicCard = () => request.post('/api/v1/public/trainee-profile/resolve', { data: { token } }).then(res => read(res));
  const badge = page.getByRole('img', { name: 'Required documents verified' });
  expect((await publicCard()).documentsVerified).toBe(false);
  await verify('PAN');
  const published = await publicCard();
  expect(published.documentsVerified).toBe(true);
  expect(JSON.stringify(published)).not.toMatch(/requirementLabel|rejectionReason|checklist|mediaType/);
  await page.goto('/share/profile#' + token);
  await expect(page.getByRole('article', { name: 'Trainee career card' }).getByRole('img', { name: 'Required documents verified' })).toBeVisible();
  expect(await changeEducation('Higher secondary (12th)')).toBe(false);
  expect(educationSlots(await current())).toEqual(['CLASS_10', 'CLASS_12']);
  expect((await publicCard()).documentsVerified).toBe(false);
  await verify('CLASS_12');
  expect((await publicCard()).documentsVerified).toBe(true);
  const reviewer = await login(request, run, 'admin');
  expect((await read(await request.get(`/api/v1/trainees/${run.trainee}`, { headers: reviewer }))).documentsVerified).toBe(true);
  expect((await read(await request.get(`/api/v1/trainees/${run.prospect}`, { headers: reviewer }))).documentsVerified).toBe(false);

  await page.goto('/trainee/journey');
  await page.getByRole('button', { name: 'Add employment', exact: true }).click();
  const job = page.getByRole('dialog', { name: 'Add employment' });
  await job.getByLabel('Job role').fill('Fixture technician');
  await job.getByLabel('Joining date').fill(sql('SELECT CURRENT_DATE - INTERVAL 1 DAY;'));
  await job.getByLabel('Pay frequency').selectOption({ index: 1 });
  const [created] = await Promise.all([smoke.waitApi('POST', employmentPath), job.getByRole('button', { name: 'Save employment' }).click()]);
  expect(created.status()).toBe(200);
  await expect(page.getByText('Employment details saved.')).toBeVisible();
  await page.goto(docsPage);
  await expect(page.getByRole('button', { name: 'Upload Masked salary credit proof' })).toBeVisible();
  await expect(page.getByRole('button', { name: 'Upload Payslips', exact: true })).toBeVisible();
  expect((await current()).employmentStatusCode).toBe('WAGE_EMPLOYED');
  await expect(badge).toHaveCount(0);
  expect((await publicCard()).documentsVerified).toBe(false);

  const employed = await login(request, run, 'trainee');
  expect((await upload(request, employed, { slot: 'BANK_CREDIT' })).status()).toBe(400);
  await verify('BANK_CREDIT', { masked: true });
  expect((await current()).documentsVerified).toBe(false);
  await verify('PAYSLIP');
  expect((await publicCard()).documentsVerified).toBe(true);
  expect(await changeEducation('Graduate')).toBe(false);
  expect(educationSlots(await current())).toEqual(['CLASS_10', 'CLASS_12', 'GRADUATE_MARKSHEET']);
  expect((await publicCard()).documentsVerified).toBe(false);

  sql(`INSERT INTO trainee_consents(trainee_id,consent_type_id,consent_status_id,purpose,policy_version,granted_at)
       SELECT ${run.trainee},consent_type_id,1,'Synthetic status test','1.0',NOW()
       FROM ref_consent_type WHERE consent_code='EMPLOYMENT_FOLLOW_UP';`);
  const reporter = await login(request, run, 'trainee');
  const survey = await read(await request.get(careerUpdatePath, { headers: reporter }));
  const question = survey.questions.find(item => item.code === 'WORK_STATUS') ?? survey.questions[0];
  const unemployed = question.options.find(option => option.label === 'Unemployed');
  await read(await request.post(careerUpdatePath, { headers: reporter, data: {
    versionId: survey.versionId, answers: [{ questionId: question.id, optionIds: [unemployed.id] }],
  } }), 201);
  expect((await current()).employmentStatusCode).toBe('UNEMPLOYED');
  expect(await required()).toEqual(['IDENTITY', 'PAN', 'CLASS_10', 'CLASS_12', 'GRADUATE_MARKSHEET']);
  expect(sql(`SELECT COUNT(*) FROM trainee_documents WHERE trainee_id=${run.trainee} AND checklist_slot IN ('BANK_CREDIT','PAYSLIP');`)).toBe('2');
});

test('each current status shows the right proof options and accepts one alternative per requirement',
  async ({ page, request, smoke, documentsFixture: run }) => {
    const statuses = [
      ['UNEMPLOYED', []],
      ['IN_TRAINING', [['TRAINING_PROOF', ['TRAINING_ENROLLMENT_LETTER', 'TRAINING_ID_CARD']]]],
      ['WAGE_EMPLOYED', [['PAYSLIP', []], ['BANK_CREDIT', []]]],
      ['SELF_EMPLOYED', [['BUSINESS_PROOF', ['BUSINESS_REGISTRATION_CERTIFICATE', 'BUSINESS_INCOME_PROOF']]]],
      ['APPRENTICE', [['APPRENTICESHIP_PROOF', ['APPRENTICESHIP_AGREEMENT', 'APPRENTICESHIP_CONTRACT']]]],
      ['IN_EDUCATION', [['STUDENT_PROOF', ['ADMISSION_LETTER', 'STUDENT_ID_CARD']]]],
      ['NOT_IN_LABOUR_FORCE', []],
    ];
    const setStatus = code => sql(`UPDATE trainees SET current_employment_status_id=(SELECT employment_status_id
      FROM ref_employment_status WHERE status_code='${code}') WHERE trainee_id=${run.trainee};`);
    const owner = await login(request, run, 'trainee');
    const reviewer = await login(request, run, 'district');
    const queued = () => request.get(review, { headers: reviewer, params: { search: run.candidateCode } }).then(response => read(response));
    for (const [status, expected] of statuses) {
      setStatus(status);
      const snapshot = await checklist(request, owner);
      expect(snapshot.employmentStatusCode).toBe(status);
      expect(snapshot.checklist.map(item => [item.slot, item.proofOptions.map(option => option.type)])).toEqual([
        ['IDENTITY', ['AADHAAR', 'PASSPORT', 'VOTER_ID', 'DRIVING_LICENSE']], ['PAN', []], ...expected,
      ]);
      expect((await upload(request, owner, { slot: 'PF' })).status()).toBe(400);
      for (const [slot, options] of expected) {
        if (options.length === 0) continue;
        expect((await upload(request, owner, { slot })).status()).toBe(400);
        expect((await upload(request, owner, { slot, proofType: 'PASSPORT' })).status()).toBe(400);
        if (status === 'IN_TRAINING') continue;
        const submitted = await read(await upload(request, owner, { slot, proofType: options[0] }), 201);
        expect((await upload(request, owner, { slot, proofType: options[1] })).status()).toBe(409);
        expect((await queued()).content.map(item => item.document.id)).toContain(submitted);
        expect((await certify(request, reviewer, submitted)).status()).toBe(204);
      }
    }

    setStatus('IN_TRAINING');
    await smoke.signIn('trainee', docsPage, run);
    const statusSection = page.getByRole('region', { name: 'Documents for your current status' });
    await expect(statusSection).toContainText('In training');
    await statusSection.getByRole('button', { name: 'Upload Training proof' }).click();
    const dialog = page.getByRole('dialog', { name: 'Upload Training proof' });
    await dialog.getByLabel('Choose one document').selectOption({ label: 'Training ID card' });
    await dialog.getByLabel(/Document file/).setInputFiles(pdf);
    const [uploaded] = await Promise.all([smoke.waitApi('POST', own), dialog.getByRole('button', { name: 'Submit for review' }).click()]);
    const id = await read(uploaded, 201);
    await expect(statusSection).toContainText('Training ID card');
    const scopedReviewer = await login(request, run, 'district');
    expect((await request.post(`${review}/${id}/verdict`, { headers: scopedReviewer, data: {
      version: 1, status: 'REJECTED', reason: 'Use a readable document.', masked: false,
    } })).status()).toBe(204);
    await page.reload();
    await statusSection.getByRole('button', { name: 'Re-upload Training proof' }).click();
    const replace = page.getByRole('dialog', { name: 'Re-upload Training proof' });
    await replace.getByLabel('Choose one document').selectOption({ label: 'Training enrollment letter' });
    await replace.getByLabel(/Document file/).setInputFiles(pdf);
    const [replaced] = await Promise.all([smoke.waitApi('POST', `${own}/${id}/replacement`),
      replace.getByRole('button', { name: 'Submit for review' }).click()]);
    expect(replaced.status()).toBe(204);
    await expect(statusSection).toContainText('Training enrollment letter');
    setStatus('NOT_IN_LABOUR_FORCE');
    expect((await certify(request, scopedReviewer, id, 2)).status()).toBe(400);
    await page.reload();
    await expect(statusSection).toContainText('No additional proof is required for this status.');
    await expect(statusSection.getByRole('button', { name: /Upload/ })).toHaveCount(0);
  });
