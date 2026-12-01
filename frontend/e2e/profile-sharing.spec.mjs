import { execFileSync } from 'node:child_process';
import { randomBytes } from 'node:crypto';
import { expect, test as liveTest } from './support/browser.mjs';
import { sql } from './support/database.mjs';
import { cleanFixtures, seedFixtures } from './support/fixtures.mjs';

const privatePath = '/api/v1/trainees/me/profile-share';
const publicPath = '/api/v1/public/trainee-profile/resolve';

async function data(response, status) {
  expect(response.status(), await response.text()).toBe(status);
  return (await response.json()).data;
}

const test = liveTest.extend({
  sharingFixtures: async ({}, use) => {
    const id = 'p314_' + randomBytes(5).toString('hex');
    try {
      await use(seedFixtures(id));
    } finally {
      cleanFixtures(id);
    }
  },
});

test('trainee publishes a private-by-default career card and can revoke its public link', async ({
  page, request, browser, smoke, sharingFixtures: run,
}) => {
  const certificate = Number(sql(`
    UPDATE training_enrollments SET enrollment_status_id=3,actual_completion_date=CURDATE()-INTERVAL 1 DAY
      WHERE trainee_id=${run.trainee} AND enrollment_number='${run.id}-assess-enroll';
    UPDATE trainees SET pincode='110001',address_line1='Private home address'
      WHERE trainee_id=${run.trainee};
    UPDATE employment_records SET reported_job_title='Solar Service Technician',
      employment_info_source_id=(SELECT employment_info_source_id FROM ref_employment_info_source WHERE source_code='TRAINEE_DECLARATION'),
      record_verification_status_id=(SELECT record_verification_status_id FROM ref_record_verification_status WHERE status_code='SELF_REPORTED')
      WHERE trainee_id=${run.trainee};
    INSERT INTO certifications(certificate_number,trainee_id,enrollment_id,course_id,program_id,issuing_body,
        issue_date,certificate_status_id,certificate_verification_status_id)
      SELECT '${run.id}-private-certificate',trainee_id,enrollment_id,course_id,program_id,'Fixture Skill Council',CURDATE(),1,1
      FROM training_enrollments WHERE trainee_id=${run.trainee} AND enrollment_number='${run.id}-assess-enroll';
    SELECT LAST_INSERT_ID();
  `));
  const assessedName = sql(`
    SET @skill=(SELECT skill_id FROM skills WHERE deleted_at IS NULL AND lifecycle_status_id=1 ORDER BY skill_id LIMIT 1);
    INSERT INTO trainee_skill_evidence(assessment_id,trainee_id,skill_id,skill_level_id)
      VALUES (${run.assessment},${run.trainee},@skill,2);
    SELECT skill_name FROM skills WHERE skill_id=@skill;
  `);
  const outsider = await request.get(privatePath);
  expect(outsider.status()).toBe(401);
  const trainee = await smoke.signIn('trainee', '/trainee/profile', run);
  const headers = { authorization: 'Bearer ' + trainee.accessToken };
  const own = async () => data(await request.get(privatePath, { headers }), 200);
  await data(await request.put('/api/v1/career-skills/me', { headers, data: {
    revision: 0, desiredJobTitle: 'Solar Project Planner',
    skills: [{ name: 'Panel fitting', levelId: 2 }, { name: 'Site inspection' }, { name: 'Wiring layout' }, { name: 'Private accounting skill' }],
  } }), 200);
  expect((await own()).publication).toBeFalsy();
  const resolve = token => request.post(publicPath, { data: { token } });
  expect((await resolve('0'.repeat(64))).status()).toBe(404);

  await page.getByRole('button', { name: 'Share my profile' }).click();
  const editor = page.getByRole('dialog', { name: 'Share my profile' });
  await expect(editor.getByRole('heading', { name: 'Asha Smoke' })).toBeVisible();
  const qrName = 'QR code for this shared profile';
  await expect(editor.getByRole('img', { name: qrName })).toHaveCount(0);
  await expect(editor.getByText('Solar Service Technician', { exact: false })).toBeVisible();
  await expect(editor.getByText('Highlighted skills (3/3)', { exact: true })).toBeVisible();
  const privateSkill = editor.getByRole('checkbox', { name: /Private accounting skill/ });
  if (await privateSkill.isChecked()) await privateSkill.uncheck();
  await editor.getByRole('checkbox', { name: /Wiring layout/ }).check();
  await editor.getByRole('checkbox', { name: 'Show Open to work' }).check();
  await editor.getByLabel('Show location').selectOption('STATE');
  await editor.getByLabel('Certificate to share').selectOption(String(certificate));
  const [published] = await Promise.all([smoke.waitApi('PUT', privatePath),
    editor.getByRole('button', { name: 'Publish share link' }).click()]);
  const { token } = await data(published, 200);
  await expect(editor.getByRole('img', { name: qrName })).toBeVisible();
  const linkText = await editor.getByRole('textbox', { name: 'Share link' }).inputValue();
  const link = new URL(linkText);
  expect(link.origin).toBe(new URL(page.url()).origin);
  expect(link.hash).toBe('#' + token);
  expect(link.pathname).toBe('/share/profile');
  expect(link.search).toBe('');
  await expect(editor.getByRole('link', { name: 'Open shared card' })).toHaveAttribute('href', linkText);
  await page.context().grantPermissions(['clipboard-read', 'clipboard-write'], { origin: link.origin });
  await editor.getByRole('button', { name: 'Copy link' }).click();
  await expect(editor.getByRole('status')).toHaveText('Link copied.');
  expect(await page.evaluate(() => navigator.clipboard.readText())).toBe(linkText);

  const response = await resolve(token);
  expect(response.headers()['cache-control']).toContain('no-store');
  expect(response.headers()['x-robots-tag']).toContain('noindex');
  const publicCard = await data(response, 200);
  expect(publicCard).toMatchObject({ name: 'Asha Smoke', role: 'Solar Service Technician', roleKind: 'CURRENT',
    completedTraining: 1, certificatesEarned: 1, openToWork: true });
  expect(publicCard.skills).toHaveLength(3);
  expect(publicCard.skills).toEqual(expect.arrayContaining([
    expect.objectContaining({ name: assessedName, assessed: true }),
    expect.objectContaining({ name: 'Wiring layout', assessed: false }),
  ]));
  expect(publicCard.certificate).toEqual({ title: 'Fixture training course ' + run.id, issuer: 'Fixture Skill Council', issuedOn: expect.any(String) });
  expect(Object.keys(publicCard).sort()).toEqual([
    'name', 'role', 'roleKind', 'location', 'openToWork', 'completedTraining', 'recentTraining', 'certificatesEarned', 'skills', 'certificate', 'documentsVerified',
  ].sort());
  expect(JSON.stringify(publicCard)).not.toMatch(/Private home address|Private accounting skill|example.invalid|9900000314|18500|110001|private-certificate|Smoke district/);
  expect(JSON.stringify(publicCard)).not.toContain(run.candidateCode);

  const guest = await browser.newContext({ viewport: { width: 1120, height: 760 } });
  try {
    const publicPage = await guest.newPage();
    const [lookup] = await Promise.all([
      publicPage.waitForResponse(res => new URL(res.url()).pathname === publicPath),
      publicPage.goto(linkText),
    ]);
    expect(lookup.request().headers().authorization).toBeUndefined();
    await expect(publicPage.getByRole('heading', { name: 'Asha Smoke' })).toBeVisible();
    await expect(publicPage.getByText('Open to work', { exact: true })).toBeVisible();
    const card = publicPage.getByRole('article', { name: 'Trainee career card' });
    const identity = await card.locator('header').boundingBox();
    const metrics = await card.locator('dl').boundingBox();
    expect(metrics.x).toBeGreaterThan(identity.x + identity.width);
    const bounds = await card.boundingBox();
    expect(bounds.width).toBeGreaterThan(bounds.height);
    const publicQr = card.getByRole('img', { name: qrName });
    await expect(publicQr).toBeVisible();
    const qrImage = process.env.SIH_PROFILE_QR_SCREENSHOT;
    if (qrImage) {
      await publicQr.screenshot({ path: qrImage });
      const decoded = execFileSync('python', ['-c',
        'import cv2,sys; print(cv2.QRCodeDetector().detectAndDecode(cv2.imread(sys.argv[1]))[0])', qrImage],
      { encoding: 'utf8' }).trim();
      expect(decoded).toBe(linkText);
    }
    const landscapeImage = process.env.SIH_PROFILE_LANDSCAPE_SCREENSHOT;
    if (landscapeImage) await card.screenshot({ path: landscapeImage });
    await publicPage.setViewportSize({ width: 375, height: 812 });
    await expect(publicQr).toBeVisible();
    await publicPage.getByText('View shared certificate', { exact: true }).click();
    await expect(publicPage.getByText('Fixture Skill Council')).toBeVisible();
    expect(await publicPage.evaluate(() => document.documentElement.scrollWidth)).toBeLessThanOrEqual(375);
    const visualPath = process.env.SIH_PROFILE_CARD_SCREENSHOT;
    if (visualPath) await publicPage.screenshot({ path: visualPath, fullPage: true });
    sql(`UPDATE employment_records SET is_current=0 WHERE trainee_id=${run.trainee};`);
    expect(await data(await resolve(token), 200)).toMatchObject({ role: 'Solar Project Planner', roleKind: 'SEEKING' });

    const [revoked] = await Promise.all([smoke.waitApi('DELETE', privatePath),
      editor.getByRole('button', { name: 'Turn off sharing' }).click()]);
    expect(revoked.status()).toBe(204);
    await expect(editor.getByRole('textbox', { name: 'Share link' })).toHaveCount(0);
    await expect(editor.getByRole('img', { name: qrName })).toHaveCount(0);
    expect((await resolve(token)).status()).toBe(404);
    await publicPage.reload();
    await expect(publicPage.getByText('This profile link is unavailable.')).toBeVisible();

    const [republished] = await Promise.all([smoke.waitApi('PUT', privatePath),
      editor.getByRole('button', { name: 'Publish share link' }).click()]);
    const second = await data(republished, 200);
    expect(second.token).not.toBe(token);
    expect((await resolve(second.token)).status()).toBe(200);
    sql(`UPDATE trainee_consents SET revoked_at=NOW() WHERE trainee_id=${run.trainee} AND consent_type_id=1;`);
    expect((await resolve(second.token)).status()).toBe(404);
    expect((await own()).canPublish).toBe(false);
    expect((await request.put(privatePath, { headers, data: second.preferences })).status()).toBe(403);
  } finally {
    await guest.close();
  }
});
