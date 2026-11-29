import { randomBytes } from 'node:crypto';
import { readFile } from 'node:fs/promises';
import { expect, test as browserTest } from './support/browser.mjs';
import { quote, sql } from './support/database.mjs';
import { cleanFixtures, seedFixtures } from './support/fixtures.mjs';

const test = browserTest.extend({
  operationsFixture: async ({}, use) => {
    const id = 'p314_' + randomBytes(5).toString('hex');
    try {
      await use(seedFixtures(id));
    } finally {
      sql(`
        DELETE e FROM data_quality_issue_events e JOIN data_quality_issues i USING (data_quality_issue_id)
        WHERE LEFT(i.issue_summary,LENGTH('${id}-quality-'))='${id}-quality-';
        DELETE FROM data_quality_issues WHERE LEFT(issue_summary,LENGTH('${id}-quality-'))='${id}-quality-';
        DELETE FROM data_quality_rules WHERE rule_code='${id}-quality';
        DELETE FROM system_event_logs WHERE event_code='${id}-operations';
      `);
      cleanFixtures(id);
    }
  },
});

const operations = '/api/v1/dashboards/specialized/operations';
const exportsPath = '/api/v1/analytics/export/specialized-operations';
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

test('operations uses a current DQI and one scoped activity period in its dashboard and exports', async ({
  page, request, smoke, operationsFixture: run,
}) => {
  const [employmentIssue, incidentDay, outsideState, outsideDistrict] = sql(`
    START TRANSACTION;
    SET @employment=(SELECT employment_id FROM employment_records WHERE employment_number='${run.id}-employment');
    SET @admin=(SELECT user_id FROM users WHERE username=${quote(run.users.admin)});
    SET @officer=(SELECT user_id FROM users WHERE username=${quote(run.users.district)});
    SET @outside=(SELECT MIN(district_id) FROM districts WHERE state_id=${run.state} AND district_id<>${run.district} AND deleted_at IS NULL);
    UPDATE employment_records SET work_state_id=NULL,work_district_id=NULL,employment_info_source_id=2,
      record_verification_status_id=2 WHERE employment_id=@employment;
    INSERT INTO data_quality_rules(rule_code,rule_name,target_entity_type,data_quality_category_id,data_quality_severity_id,lifecycle_status_id)
    VALUES ('${run.id}-quality','${run.id} trainee record check','Trainee',1,2,1);
    SET @rule=LAST_INSERT_ID();
    INSERT INTO data_quality_issues(data_quality_rule_id,data_quality_category_id,data_quality_severity_id,data_quality_issue_status_id,
      data_quality_detection_source_id,entity_type,entity_id,issue_summary,detected_at,assigned_user_id)
    VALUES (@rule,1,2,1,1,'Trainee',${run.trainee},'${run.id}-quality-old',CURRENT_DATE-INTERVAL 18 DAY,NULL),
           (NULL,1,2,1,1,'Trainee',${run.trainee},'${run.id}-quality-duplicate',CURRENT_DATE-INTERVAL 2 DAY,NULL),
           (NULL,1,3,3,1,'EmploymentRecord',@employment,'${run.id}-quality-employment',CURRENT_DATE-INTERVAL 1 DAY,@admin);
    SET @issue=(SELECT data_quality_issue_id FROM data_quality_issues WHERE issue_summary='${run.id}-quality-employment');
    INSERT INTO system_event_logs(system_event_category_id,system_event_severity_id,event_code,actor_user_id,entity_type,
      entity_id,event_summary,occurred_at)
    SELECT 1,s.system_event_severity_id,'${run.id}-operations',e.actor_id,e.target_type,e.target_id,'Operations fixture',
      TIMESTAMP(CURRENT_DATE-INTERVAL e.days_ago DAY,'10:00:00')
    FROM (
      SELECT 'ERROR' severity,NULL actor_id,'District' target_type,${run.district} target_id,2 days_ago
      UNION ALL SELECT 'ERROR',NULL,'Trainee',${run.trainee},2
      UNION ALL SELECT 'CRITICAL',NULL,'District',${run.district},2
      UNION ALL SELECT 'WARNING',@officer,NULL,NULL,2
      UNION ALL SELECT 'ERROR',NULL,'District',${run.district},10
      UNION ALL SELECT 'ERROR',NULL,'District',${run.district},-1
      UNION ALL SELECT 'CRITICAL',@officer,'District',@outside,2
    ) e JOIN ref_system_event_severity s ON s.severity_code=e.severity;
    COMMIT;
    SELECT @issue,CURRENT_DATE-INTERVAL 2 DAY,
      (SELECT MIN(state_id) FROM states WHERE state_id<>${run.state} AND deleted_at IS NULL),@outside;
  `).split('\t');
  const [district, state, admin, provider] = await Promise.all(
    ['district', 'stateadmin', 'admin', 'provider'].map(role => login(request, run, role)));
  const get = async (days, headers = district, params = {}) =>
    data(await request.get(operations, { headers, params: { days, ...params } }));
  const short = await get(7);
  expect(short.scorecard).toMatchObject({
    eligiblePopulation: 9, distinctAffectedEntities: 2, cleanEntitiesEstimate: 7,
    dataCleanlinessIndexPct: 77.78, totalActiveIssues: 2,
  });
  expect(short.scorecard.domainBreakdown).toEqual(expect.arrayContaining([
    expect.objectContaining({ entityType: 'EmploymentRecord', eligibleCount: 1, distinctAffectedCount: 1, activeIssueCount: 1 }),
    expect.objectContaining({ entityType: 'Trainee', eligibleCount: 2, distinctAffectedCount: 1, activeIssueCount: 2 }),
  ]));
  expect(short.scorecard.topFailingRules).toEqual([]);
  expect(short.health).toMatchObject({ errorEventCount: 2, criticalEventCount: 1, warningEventCount: 1 });
  expect(short.incidents).toHaveLength(7);
  expect(short.incidents.find(row => row.day === incidentDay)).toEqual({ day: incidentDay, errors: 2, critical: 1 });
  const long = await get(30);
  expect(long.scorecard).toMatchObject({ dataCleanlinessIndexPct: 77.78, totalActiveIssues: 3 });
  expect(long.scorecard.topFailingRules).toEqual([expect.objectContaining({ ruleCode: run.id + '-quality', activeIssueCount: 1 })]);
  expect(long.health.errorEventCount).toBe(3);
  expect(long.incidents.reduce((sum, row) => sum + row.errors, 0)).toBe(long.health.errorEventCount);
  expect((await get(7, state, { districtId: run.district })).incidents).toEqual(short.incidents);
  expect((await get(7, admin, { districtId: run.district })).incidents).toEqual(short.incidents);
  expect((await get(7, state, { districtId: outsideDistrict })).incidents.find(row => row.day === incidentDay).critical)
    .toBeGreaterThanOrEqual(1);
  for (const path of [operations, exportsPath + '/csv', exportsPath + '/json']) {
    expect((await request.get(path, { headers: district, params: { districtId: outsideDistrict } })).status()).toBe(403);
    expect((await request.get(path, { headers: state, params: { stateId: outsideState } })).status()).toBe(403);
    expect((await request.get(path, { headers: provider })).status()).toBe(403);
    expect((await request.get(path, { headers: district, params: { days: 6 } })).status(), path).toBe(400);
  }
  expect((await request.get('/actuator/prometheus', { headers: district })).status()).toBe(403);
  await data(await request.post(`/api/v1/data-quality-issues/${employmentIssue}/resolve`, {
    headers: admin, data: { resolutionNotes: 'Confirmed the fixture correction' },
  }));
  const after = await get(7);
  expect(after.scorecard).toMatchObject({
    distinctAffectedEntities: 1, dataCleanlinessIndexPct: 88.89, totalActiveIssues: 1, resolvedIssueCount: 1,
  });
  const json = await request.get(exportsPath + '/json', { headers: district, params: { days: 7 } });
  expect(json.status()).toBe(200);
  const downloaded = await json.json();
  expect(downloaded.incidents).toEqual(after.incidents);
  expect(downloaded.scorecard.dataCleanlinessIndexPct).toBe(88.89);

  await smoke.signIn('stateadmin', `/analytics/specialized?view=operations&districtId=${run.district}`, run);
  await expect(page.getByLabel('State', { exact: true })).toBeDisabled();
  await expect(page.getByLabel('District', { exact: true })).toHaveValue(String(run.district));
  await expect(page.getByRole('button', { name: 'Data quality and operations', exact: true })).toHaveAttribute('aria-pressed', 'true');
  await expect(page.getByRole('img', { name: 'Data cleanliness index 88.89%' })).toBeVisible();
  await expect(page.getByRole('link', { name: 'View live backend diagnostics' })).toHaveCount(0);
  const [filtered] = await Promise.all([
    smoke.waitApi('GET', operations), page.getByLabel('Reporting period').selectOption('7'),
  ]);
  expect(new URL(filtered.url()).searchParams.get('days')).toBe('7');
  await expect(page.getByText(/Last 7 calendar days. Counts reflect/)).toBeVisible();
  await expect(page.getByRole('img', { name: 'Data cleanliness index 88.89%' })).toBeVisible();
  await expect(page.getByRole('row', { name: /Employment records 1 0 0 100%/ })).toBeVisible();
  await page.getByText('Daily incident counts', { exact: true }).click();
  await expect(page.getByRole('row', { name: `${incidentDay} 2 1` })).toBeVisible();
  await expect(page.getByText('Suppressed', { exact: true })).toHaveCount(0);

  await page.getByRole('button', { name: 'Export MIS report', exact: true }).click();
  const dialog = page.getByRole('dialog', { name: 'Export MIS report' });
  await expect(dialog.getByLabel('Report', { exact: true })).toHaveValue('specialized-operations');
  await expect(dialog.getByText(/Last 7 calendar days/)).toBeVisible();
  await dialog.getByLabel('Save destination').selectOption('browser');
  const [csv] = await Promise.all([
    smoke.waitApi('GET', exportsPath + '/csv'), dialog.getByRole('button', { name: 'Start export' }).click(),
  ]);
  expect(csv.status()).toBe(200);
  expect(new URL(csv.url()).searchParams.get('days')).toBe('7');
  const save = page.getByRole('link', { name: 'Save to browser downloads' });
  const [download] = await Promise.all([page.waitForEvent('download'), save.click()]);
  const rows = await readFile(await download.path(), 'utf8');
  expect(download.suggestedFilename()).toBe('specialized-operations.csv');
  expect(rows).toContain('Data quality,Current record cohort,,Cleanliness index percent,88.89');
  expect(rows).toContain(`Operations,Daily incidents,${incidentDay},Errors,2`);
});
