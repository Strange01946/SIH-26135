import { execFileSync } from 'node:child_process';
import { randomBytes } from 'node:crypto';
import { writeFile } from 'node:fs/promises';
import { join } from 'node:path';
import { expect, test as liveTest } from './support/browser.mjs';
import { loopbackFrontend, sql } from './support/database.mjs';
import { cleanFixtures, seedFixtures } from './support/fixtures.mjs';

const lookup = '/api/v1/public/certificates/resolve';
const publicPdf = '/api/v1/public/certificates/pdf';
const artifacts = process.env.SIH_CERTIFICATE_TEST_RENDER_DIR;

const test = liveTest.extend({
  certificateFixture: async ({}, use) => {
    const id = 'p314_' + randomBytes(5).toString('hex');
    try {
      await use(seedFixtures(id));
    } finally {
      cleanFixtures(id);
    }
  },
});

async function assertQr(pdf, name, expected) {
  expect(pdf.subarray(0, 4).toString()).toBe('%PDF');
  if (!artifacts) return;
  const path = join(artifacts, name);
  await writeFile(path + '.pdf', pdf);
  execFileSync('pdftoppm', ['-f', '1', '-l', '1', '-r', '144', '-png', '-singlefile', path + '.pdf', path]);
  const decoded = execFileSync('python', ['-c',
    'import cv2,sys; print(cv2.QRCodeDetector().detectAndDecode(cv2.imread(sys.argv[1]))[0])', path + '.png'],
  { encoding: 'utf8' }).trim();
  expect(decoded).toBe(expected);
}

test('issued certificate QR opens public status and PDF, and preserves the link after revocation', async ({
  request, browser, smoke, certificateFixture: run,
}) => {
  const number = run.id + '-public-proof';
  const id = Number(sql(`
    UPDATE training_enrollments SET enrollment_status_id=3,actual_completion_date=CURDATE()-INTERVAL 1 DAY
      WHERE trainee_id=${run.trainee} AND enrollment_number='${run.id}-assess-enroll';
    INSERT INTO certifications(certificate_number,trainee_id,enrollment_id,course_id,program_id,issuing_body,
        issue_date,certificate_status_id,certificate_verification_status_id)
      SELECT '${number}',trainee_id,enrollment_id,course_id,program_id,'Fixture Skill Council',CURDATE(),1,1
      FROM training_enrollments WHERE trainee_id=${run.trainee} AND enrollment_number='${run.id}-assess-enroll';
    SELECT LAST_INSERT_ID();
  `));
  expect(id).toBeGreaterThan(0);
  const privatePdf = '/api/v1/certifications/' + id + '/download';
  expect((await request.get(privatePdf)).status()).toBe(401);
  const trainee = await smoke.signIn('trainee', '/trainee/assessments', run);
  const headers = { authorization: 'Bearer ' + trainee.accessToken };
  const [first, second] = await Promise.all([request.get(privatePdf, { headers }), request.get(privatePdf, { headers })]);
  expect(first.status(), first.ok() ? '' : await first.text()).toBe(200);
  expect(second.status(), second.ok() ? '' : await second.text()).toBe(200);
  const token = sql(`SELECT verification_token FROM certificate_verification_links WHERE certification_id=${id};`);
  expect(token).toMatch(/^[0-9a-f]{48}$/);
  const url = loopbackFrontend + '/certificates/verify#' + token;
  await assertQr(await first.body(), 'legacy-certificate', url);
  expect(await second.body()).toEqual(await first.body());

  const resultId = Number(sql(`
    INSERT INTO trainee_assessments(assessment_id,enrollment_id,trainee_id,assessment_date,evaluator_user_id)
      SELECT a.assessment_id,c.enrollment_id,c.trainee_id,CURDATE(),a.evaluator_user_id
      FROM assessments a CROSS JOIN certifications c WHERE a.assessment_id=${run.assessment} AND c.certification_id=${id};
    SET @attempt=LAST_INSERT_ID();
    INSERT INTO assessment_results(trainee_assessment_id,trainee_id,maximum_score,obtained_score,score_percentage,
      assessment_outcome_id,result_declared_at)
      VALUES (@attempt,${run.trainee},100,92,92,2,NOW());
    SET @result=LAST_INSERT_ID();
    UPDATE certifications SET assessment_result_id=@result WHERE certification_id=${id};
    INSERT INTO batch_assessment_publications(assessment_id,batch_id,starts_at,venue,brief,published_by)
      SELECT assessment_id,batch_id,NOW(),'Private fixture venue','Private fixture brief',evaluator_user_id
      FROM assessments WHERE assessment_id=${run.assessment};
    SELECT @result;
  `));
  const managed = await request.get('/api/v1/assessment-results/' + resultId + '/document', { headers });
  expect(managed.status(), managed.ok() ? '' : await managed.text()).toBe(200);
  await assertQr(await managed.body(), 'landscape-certificate', url);

  const checked = await request.post(lookup, { data: { token } });
  expect(checked.status()).toBe(200);
  expect(checked.headers()['cache-control']).toContain('no-store');
  expect(checked.headers()['x-robots-tag']).toContain('noindex');
  expect((await checked.json()).data).toEqual({
    certificateNumber: number, traineeName: 'Asha Smoke', training: 'Fixture training course ' + run.id,
    issuer: 'Fixture Skill Council', issueDate: expect.any(String), status: 'ISSUED', documentsVerified: false,
  });
  expect((await request.post(lookup, { data: { token: number } })).status()).toBe(404);
  expect((await request.post(lookup, { data: { token: '0'.repeat(48) } })).status()).toBe(404);
  const shareable = await request.post(publicPdf, { form: { token } });
  expect(shareable.status()).toBe(200);
  expect(shareable.headers()['content-disposition']).toContain('inline');
  await assertQr(await shareable.body(), 'public-certificate', url);

  const visitor = await browser.newContext({ viewport: { width: 390, height: 820 } });
  try {
    const publicPage = await visitor.newPage();
    await publicPage.goto(url);
    await expect(publicPage.getByRole('heading', { name: 'Certificate verification' })).toBeVisible();
    await expect(publicPage.getByRole('status')).toHaveText('Valid and issued');
    await expect(publicPage.getByText(number, { exact: true })).toBeVisible();
    const view = publicPage.getByRole('button', { name: 'View certificate PDF' });
    const [pdfRequest] = await Promise.all([
      visitor.waitForEvent('request', event => new URL(event.url()).pathname === publicPdf),
      view.click(),
    ]);
    expect(pdfRequest.method()).toBe('POST');
    expect(pdfRequest.headers().authorization).toBeUndefined();
    expect((await pdfRequest.response()).status()).toBe(200);

    sql(`UPDATE certifications SET certificate_status_id=3 WHERE certification_id=${id} AND certificate_number='${number}';`);
    await publicPage.reload();
    await expect(publicPage.getByRole('status')).toHaveText('Revoked');
    await expect(view).toHaveCount(0);
    expect((await request.post(publicPdf, { form: { token } })).status()).toBe(404);
  } finally {
    await visitor.close();
  }
});
