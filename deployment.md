# Deploy SIH26135 on Railway and Vercel

Deploy the Spring Boot API and the `SIH26135` MySQL database in the **same Railway project and environment**. Deploy the React frontend on **Vercel**. The browser calls the Railway API over HTTPS, and the API connects to MySQL over Railway’s private network.

**OTP email uses Gmail API over HTTPS.** Spring Boot generates, stores, and verifies the codes and uses one authorized Gmail mailbox to send them. This works with Railway’s outbound HTTPS on Free, Trial, and Hobby, subject to each plan’s hosting limits. The authorization is a one-time setup for your sender account. Trainees, providers, and employers receive OTPs in their own inboxes. [Gmail API sending](https://developers.google.com/workspace/gmail/api/guides/sending) · [Railway outbound networking](https://docs.railway.com/networking/outbound-networking)

Commands labelled **PowerShell** run on your Windows computer. Commands labelled **MySQL Shell** run after you open `mysqlsh`. Replace values such as `YOUR_DB_PROXY_HOST` and the example domains with your own values.

## 1. Prepare the code and deployment credentials

1. Review `git status --short` from `E:\project`. Commit the app changes you want to deploy, including new source files, the frontend lockfile, and database migrations. Push the commit to the GitHub branch you will select on both platforms. Check the commit on GitHub before importing the project.
2. Keep database dumps, environment files, and credentials outside the repository. Set up the sender OAuth credentials below. Revoke the old Gmail app password if it was used only for OTP delivery. [Google app passwords](https://support.google.com/accounts/answer/185833)
3. Give the deployed super admin a new password and an email you control. If you are importing the original local admin, use the one-time password reset in step 5 before exposing the service. Use synthetic data for the college presentation, especially for identity documents, pay proofs, and resumes.
4. Generate independent secrets on your computer and save them in a password manager. The following commands display them in your private terminal so you can copy them into Railway. Preserve the existing document key if you are transferring encrypted uploads.

```powershell
# JWT_SECRET
node -p "require('node:crypto').randomBytes(32).toString('hex')"
# REGISTRATION_OTP_HMAC_KEY
node -p "require('node:crypto').randomBytes(32).toString('base64')"
# SIH_TRAINEE_DOCUMENT_KEY, only for a database with no existing encrypted uploads
node -p "require('node:crypto').randomBytes(32).toString('base64')"
```

### Set up Gmail API for OTP email

If you already have the OAuth client ID, client secret, and a working refresh token for the sender, go straight to step 5 below. Use the OAuth client and sender mailbox you authorized when you generated the refresh token.

1. In Google Cloud Console, create or select a project you own. Go to **APIs & Services → Library**, search for **Gmail API**, and enable it. Then open **Google Auth Platform** and complete **Branding**, **Audience**, and **Data Access**. Set the app name and support email and add the send-only scope `https://www.googleapis.com/auth/gmail.send`. [Gmail API scopes](https://developers.google.com/workspace/gmail/api/auth/scopes)
2. If Google offers **Personal** mode and only your own account will authorize the sender, use it. Otherwise, for a personal Gmail account, choose **External** and add the Gmail sender under **Test users** while you are in **Testing**. External Testing refresh tokens for `gmail.send` expire after **7 days**. For a longer-running deployment, use Personal mode where eligible or follow Google’s publishing and verification requirements for your selected audience. Users receiving OTPs are email recipients and do not authorize the OAuth client. [Google Auth Platform setup](https://support.google.com/cloud/answer/15544987) · [Google refresh token expiration](https://developers.google.com/identity/protocols/oauth2#expiration)
3. Open **Google Auth Platform → Clients → Create client**. Choose **Web application**. Under **Authorized redirect URIs**, add `https://developers.google.com/oauthplayground`. Save the **Client ID** and **Client secret** in your password manager. This redirect is for getting the initial refresh token. Your Railway and Vercel URLs do not participate in the authorization flow. [Google web server OAuth](https://developers.google.com/identity/protocols/oauth2/web-server)
4. Open **OAuth 2.0 Playground**. Click the gear icon, choose **Server-side** and **Offline** access if prompted, tick **Use your own OAuth credentials**, and enter your client ID and client secret. In Step 1, paste `https://www.googleapis.com/auth/gmail.send` into the scope box and choose **Authorize APIs**. Sign in as the Gmail mailbox you want to send from and grant the send permission. In Step 2, click **Exchange authorization code for tokens** and copy the **Refresh token**. Use your own client credentials for this exchange. [Google OAuth 2.0 Playground](https://developers.google.com/oauthplayground/)
5. Use the following four values in **Railway → backend → Variables**. The backend obtains and refreshes access tokens automatically. Use the address of the Gmail account you authorized in step 4.

   | Variable | Value |
   | --- | --- |
   | `GMAIL_API_CLIENT_ID` | Your Google OAuth client ID |
   | `GMAIL_API_CLIENT_SECRET` | The same OAuth client’s secret |
   | `GMAIL_API_REFRESH_TOKEN` | The refresh token for the sender mailbox |
   | `GMAIL_API_FROM_EMAIL` | The Gmail address you authorized |

   For a local test, set the same values in the PowerShell window that starts Spring Boot. Use PowerShell 7 for `-MaskInput`. Keep the OTP HMAC key configured as above. These values are scoped to that PowerShell session and the backend it launches. Set them again if you start the backend from a new terminal.

   ```powershell
   $env:GMAIL_API_CLIENT_ID = Read-Host 'Google OAuth client ID'
   $env:GMAIL_API_CLIENT_SECRET = Read-Host 'Google OAuth client secret' -MaskInput
   $env:GMAIL_API_REFRESH_TOKEN = Read-Host 'Gmail refresh token' -MaskInput
   $env:GMAIL_API_FROM_EMAIL = Read-Host 'Authorized Gmail sender address'
   ```

### Local Gmail API verification

Verified on **1 December 2026** using `SIH26135_TEST` and a real Gmail inbox. Trainee registration received both the first code and the resend. The browser rejected an incorrect and a replaced code, then completed registration with the new code. Forgot Password received its own email, updated the password, and rejected the old password and session. The first registration request returned HTTP `503`. The retry and resend succeeded. Use step 7 to verify delivery from the Railway deployment.

## 2. Prepare and export your local main database

Use the existing local main database, `SIH26135`, as the source. The app validates the schema at startup. Copying an empty MySQL service or setting `DB_NAME` alone will not create the required tables. Keep `SIH26135_TEST` and test fixtures on your computer.

1. Open MySQL Shell against **local MySQL**. Use `mysqlsh.exe` from its installation folder if it is not on your `PATH`. Use your local database’s administrative username and enter its password at the prompt.

   ```powershell
   mysqlsh --mysql --js --host=127.0.0.1 --port=3306 --user=root --password
   ```

2. In MySQL Shell, check the server and export a private backup. Create the parent `sih-deploy` folder first and use a new or empty folder name for each export. The option below makes views portable across servers by removing their old definer and using the caller’s privileges.

   ```javascript
   session.runSql("SELECT @@hostname AS server, @@port AS port, VERSION() AS version");
   var sourceCatalog = session.runSql("SELECT SCHEMA_NAME FROM information_schema.schemata WHERE LOWER(SCHEMA_NAME)='sih26135'").fetchOne()[0];
   println(sourceCatalog);
   util.dumpSchemas([sourceCatalog], "C:/Users/YOUR_WINDOWS_USER/sih-deploy/SIH26135-export", {compatibility: ["strip_definers"], threads: 2});
   ```

   Keep the export somewhere private. It includes the selected main database’s schema and data. MySQL server accounts are separate. **Write down the exact spelling** printed by `println(sourceCatalog)`. Windows MySQL commonly stores the name as `sih26135`. Keep that spelling on Railway because MySQL views can reference the original catalog name and Linux MySQL can distinguish case. The cloud commands below show `sih26135`. Use `SIH26135` in them if that is the spelling your export reports. [MySQL Shell schema export](https://dev.mysql.com/doc/mysql-shell/8.4/en/mysql-shell-utilities-dump-instance-schema.html) · [MySQL identifier case sensitivity](https://dev.mysql.com/doc/refman/8.0/en/identifier-case-sensitivity.html)

3. If your main database is behind the current code, apply **only the missing migrations**, in number order, before starting the cloud API. The files are in [`database/`](database/). An older main installation may need several of phases 20–50. Check its actual schema, or apply and verify the missing changes on a separate restore before the real deployment. Phase 19 is a read-only check and phase 17 was skipped. Phase 22 stops if legacy dedicated centres still exist. Resolve those records and their dependencies before proceeding.

   For an existing installation with the document checklist from phase 46, switch to SQL mode and run the applicable missing migrations against the intended `SIH26135` catalog. Read the result of each script before moving on.

   ```sql
   \sql
   USE SIH26135;
   SELECT DATABASE(), @@hostname;
   \source E:/project/database/phase-47-registration-email-otp.sql
   \source E:/project/database/phase-48-password-reset.sql
   \source E:/project/database/phase-49-recruitment-invitations.sql
   \source E:/project/database/phase-50-current-status-document-proofs.sql
   SHOW COLUMNS FROM registration_otp_challenges LIKE 'purpose';
   SHOW COLUMNS FROM users LIKE 'session_version';
   SHOW TABLES LIKE 'trainee_open_to_work';
   SHOW TABLES LIKE 'recruitment_invitations';
   SHOW COLUMNS FROM trainee_documents LIKE 'proof_context';
   ```

   You can apply missing SQL migrations to the **Railway copy** after step 3 instead. If you change the local source schema or data, export it again to a new folder and import the final export. [MySQL Shell `source` command](https://dev.mysql.com/doc/mysql-shell/8.4/en/mysql-shell-commands.html)

4. Check the main database’s geography and job catalog. If they are missing, run the installers below **on your PC** after the relevant schema is in place, then make the final export. These installers are hardwired to local MySQL on `127.0.0.1:3306`. The geography installer preserves existing geography IDs. The technology installer applies phase 44 and installs the 100 bundled roles with their skill targets.

   ```powershell
   Set-Location E:\project
   $env:DB_USERNAME = Read-Host 'Local MySQL username'
   $env:DB_PASSWORD = Read-Host 'Local MySQL password' -MaskInput
   node database/install-india-geography.mjs --catalog SIH26135
   node database/install-india-geography.mjs --catalog SIH26135 --verify
   node database/install-tech-job-catalog.mjs SIH26135
   Remove-Item Env:DB_USERNAME, Env:DB_PASSWORD
   ```

   Use PowerShell 7 for `-MaskInput`. The bundled geography snapshot contains 36 states and union territories and 790 districts. [Geography reference data](database/reference/README.md)

## 3. Create Railway MySQL and restore the export

1. In Railway, create an empty project. Add **Database → MySQL** in the production environment. Use official MySQL 8.0 or 8.4 and keep the service’s persistent database volume. Use MySQL Shell 8.4 or later if the server you are connecting to is 8.4. Make a note of the service name. The examples use `MySQL`. [Railway MySQL setup](https://docs.railway.com/databases/mysql)
2. On the **MySQL service**, open **Settings → Networking** and enable **TCP Proxy** for internal port `3306` if external access is not already enabled. Copy the generated public hostname and proxy port. Use the MySQL admin credentials from Railway’s Connect panel. The public proxy port is usually different from `3306`. [Railway TCP Proxy](https://docs.railway.com/networking/tcp-proxy)
3. Connect from your PC over TLS. In the command below, replace all `YOUR_…` values.

   ```powershell
   mysqlsh --mysql --js --ssl-mode=REQUIRED --host=YOUR_DB_PROXY_HOST --port=YOUR_DB_PROXY_PORT --user=YOUR_MYSQL_ADMIN --password
   ```

4. In MySQL Shell, confirm you are connected to the **Railway** server. `SHOW STATUS` should show a non-empty TLS cipher. Check that the `SIH26135` destination is empty before you load the final export. The template may have a separate default database such as `railway`. Leave it alone.

   ```javascript
   session.runSql("SELECT @@hostname AS server, VERSION() AS version");
   session.runSql("SHOW SESSION STATUS LIKE 'Ssl_cipher'");
   session.runSql("SELECT COUNT(*) AS existing_objects FROM information_schema.tables WHERE LOWER(table_schema)='sih26135'");
   ```

5. For an empty destination, import from the same PC that holds the export. MySQL Shell needs `local_infile` enabled for the duration of the import. This command restores its previous value afterward. If `SIH26135` already contains data, stop and verify what it contains before planning a restore.

   ```javascript
   var previousLocalInfile = Number(session.runSql("SELECT @@GLOBAL.local_infile").fetchOne()[0]);
   session.runSql("SET GLOBAL local_infile = ON");
   try { util.loadDump("C:/Users/YOUR_WINDOWS_USER/sih-deploy/SIH26135-export", {threads: 2, loadUsers: false}); } finally { session.runSql("SET GLOBAL local_infile = " + (previousLocalInfile ? "ON" : "OFF")); }
   ```

   Check that the import completed without errors. If you are applying missing migrations on Railway, do that now as the database administrator, with the imported catalog selected. [MySQL Shell dump loading](https://dev.mysql.com/doc/mysql-shell/8.4/en/mysql-shell-utilities-load-dump.html)

6. Create a dedicated MySQL login for the API. This is separate from the app’s super-admin username. Copy the generated password to Railway as `DB_PASSWORD` in step 4. Before disconnecting, compare the reference counts with the source database and confirm that `session_version` exists.

   ```sql
   \sql
   USE sih26135;
   SELECT DATABASE(), @@hostname;
   SELECT COUNT(*) AS lgd_states FROM states WHERE lgd_code IS NOT NULL AND deleted_at IS NULL;
   SELECT COUNT(*) AS lgd_districts FROM districts WHERE lgd_code IS NOT NULL AND deleted_at IS NULL;
   SELECT COUNT(*) AS tech_roles FROM tech_catalog_roles;
   SHOW COLUMNS FROM users LIKE 'session_version';
   CREATE USER 'sih_app'@'%' IDENTIFIED BY RANDOM PASSWORD;
   GRANT SELECT, INSERT, UPDATE, DELETE, SHOW VIEW ON sih26135.* TO 'sih_app'@'%';
   ```

   Create `sih_app` once. Use the password you saved if the same account already exists. [MySQL `CREATE USER`](https://dev.mysql.com/doc/refman/8.0/en/create-user.html)

7. Disable the MySQL public TCP proxy after the import and any remaining SQL work. Keep the API and database in the same Railway environment so the backend can connect privately. Enable scheduled database volume backups in Railway. [Private networking](https://docs.railway.com/networking/private-networking/how-it-works) · [Railway volume backups](https://docs.railway.com/volumes/backups)

## 4. Configure the Railway backend

1. In the same project, add a service from your **GitHub repo**. Select the branch with the code from step 1. Name the service `backend` or a name you recognize.
2. In the backend service’s **Settings**, use the following settings. Set its variables before deploying the service with a public domain.

   | Railway setting | Value |
   | --- | --- |
   | Root Directory | `/backend` |
   | Builder | Railpack |
   | Build Command | `mvn -B -Dmaven.test.skip=true package` |
   | Start Command | `java -Djava.awt.headless=true -jar target/sih26135-backend-0.1.0-SNAPSHOT.jar --server.address=0.0.0.0 --server.port=$PORT` |
   | Healthcheck Path | `/actuator/health/readiness` |
   | Replicas | `1` |

   The start command runs inside Railway’s Linux service. `$PORT` is expanded there. Railway runs the build and start commands relative to `/backend`. [Railway monorepo configuration](https://docs.railway.com/deployments/monorepo) · [Railpack Java](https://railpack.com/languages/java) · [Railway health checks](https://docs.railway.com/deployments/healthchecks)

3. On the **backend** service’s **Variables** tab, add these values. Use the actual MySQL service name in the two references. The example frontend origin can be set provisionally if you have yet to create the Vercel project. Replace it with the real origin in step 7.

   | Variable | Value |
   | --- | --- |
   | `RAILPACK_JDK_VERSION` | `17` |
   | `PORT` | `8080` |
   | `DB_HOST` | `${{MySQL.MYSQLHOST}}`, the private MySQL hostname |
   | `DB_PORT` | `${{MySQL.MYSQLPORT}}`, the private MySQL port |
   | `DB_NAME` | Exact catalog name from the import, usually `sih26135` when exporting from Windows |
   | `DB_USERNAME` | `sih_app` |
   | `DB_PASSWORD` | Generated password for `sih_app` |
   | `JWT_SECRET` | JWT secret generated in step 1 |
   | `REGISTRATION_OTP_HMAC_KEY` | Base64 OTP key generated in step 1 |
   | `SIH_TRAINEE_DOCUMENT_KEY` | Base64 key for exactly 32 bytes. Reuse the same key if moving existing encrypted uploads. |
   | `SECURITY_CORS_ALLOWED_ORIGINS` | `https://YOUR-PROJECT.vercel.app` |
   | `CERTIFICATE_PUBLIC_ORIGIN` | `https://YOUR-PROJECT.vercel.app` |
   | `COMMUNICATION_PROVIDER_MODE` | `LIVE`, required for `SIH26135` |
   | `COMMUNICATION_LIVE_RECIPIENT_OVERRIDE_ENABLED` | `false` |
   | `COMMUNICATION_ALLOW_TEST_WEBHOOK_SIGNATURES` | `false` |
   | `GMAIL_API_CLIENT_ID` | Your Gmail API OAuth client ID from step 1 |
   | `GMAIL_API_CLIENT_SECRET` | Your Gmail API OAuth client secret from step 1 |
   | `GMAIL_API_REFRESH_TOKEN` | Gmail sender refresh token from step 1 |
   | `GMAIL_API_FROM_EMAIL` | Authorized Gmail sender address |

   Add all four Gmail values to the Railway **backend** service and apply the staged changes. Railway reads its own service variables when it deploys. Store the client secret and refresh token as backend secrets. [Railway service variables](https://docs.railway.com/variables)

   If your local `local-demo` backend generated the document key file at `%USERPROFILE%\.sih26135\trainee-documents.key`, it contains the raw bytes. In a private terminal, convert those bytes to Base64 with `[Convert]::ToBase64String([IO.File]::ReadAllBytes("$env:USERPROFILE\.sih26135\trainee-documents.key"))` and set that exact value on Railway. If local deployment used `SIH_TRAINEE_DOCUMENT_KEY` already, use that value instead. Keep a backup of the key with your secrets. [Railway variables and references](https://docs.railway.com/variables)

4. Use the default Spring profile for deployment. Leave `SPRING_PROFILES_ACTIVE` unset and leave Swagger and Hibernate schema generation at their defaults. For a regular deployment, set `APP_BOOTSTRAP_SUPERADMIN_ENABLED=false` after step 5.
5. If your exported database lacks the Communication Center’s dispatch tables, follow the [queue setup](#optional-communication-center-queue-setup) below. Account OTPs send directly through Gmail API. For bulk file staging across API redeployments, attach a backend volume at `/data` and set `IMPORT_PIPELINE_STAGING_DIRECTORY=/data/imports`. Trainee documents and application resumes are stored in MySQL. [Railway volume mounts](https://docs.railway.com/volumes)

## 5. Secure the super-admin account and publish the API

Deploy the backend with its public domain still disabled. Choose the starting case that matches the imported database.

- **An active super admin already has a private password.** Set `APP_BOOTSTRAP_SUPERADMIN_ENABLED=false` and deploy.
- **There is no super admin.** For one deployment, set `APP_BOOTSTRAP_SUPERADMIN_ENABLED=true`, `APP_BOOTSTRAP_SUPERADMIN_USERNAME` to your chosen username, `APP_BOOTSTRAP_SUPERADMIN_EMAIL` to an inbox you control, and `APP_BOOTSTRAP_SUPERADMIN_PASSWORD` to a strong new password. Check the deployment logs for successful initialization.
- **The imported super admin still uses the local password.** For one deployment, set `APP_BOOTSTRAP_SUPERADMIN_ENABLED=true`, `APP_BOOTSTRAP_SUPERADMIN_USERNAME` to the existing super-admin username, `APP_BOOTSTRAP_SUPERADMIN_PASSWORD` to a strong new password, and `APP_BOOTSTRAP_SUPERADMIN_RESETPASSWORD=true`. This resets the password of the named existing super admin. The account keeps the recovery email in the imported `users` record, so check it before relying on Forgot password.

After one-time account setup, set `APP_BOOTSTRAP_SUPERADMIN_ENABLED=false`, remove the temporary password and reset variables, and redeploy. The bootstrap configuration is implemented in [`SuperAdminBootstrapRunner.java`](backend/src/main/java/in/gov/sih/sih26135/bootstrap/SuperAdminBootstrapRunner.java).

When Railway reports a healthy deployment, open **backend → Settings → Networking → Public Networking → Generate Domain**. Use port `8080` if asked for a target. Copy the HTTPS origin, for example `https://YOUR-BACKEND.up.railway.app`. Open `https://YOUR-BACKEND.up.railway.app/actuator/health/readiness` and check for HTTP `200` with status `UP`. [Railway domains](https://docs.railway.com/networking/domains/working-with-domains)

## 6. Deploy the frontend on Vercel

1. Create `frontend/vercel.json` with the content below. Commit and push it. The rewrite lets React Router handle direct visits and refreshes on routes such as `/forgot-password`, `/admin/careers`, `/certificates/verify`, and `/share/profile`.

   ```json
   {
     "rewrites": [{ "source": "/(.*)", "destination": "/index.html" }]
   }
   ```

   [Vite on Vercel](https://vercel.com/docs/frameworks/frontend/vite) · [Single-page app routing on Vercel](https://vercel.com/kb/guide/why-is-my-deployed-project-giving-404)

2. In Vercel, choose **Add New → Project**. Import the same GitHub repository. Choose these settings before the first deployment.

   | Vercel setting | Value |
   | --- | --- |
   | Root Directory | `frontend` |
   | Framework Preset | **Vite** |
   | Node.js Version | **24.x** |
   | Install Command | `npm ci` |
   | Build Command | `npm run build` |
   | Output Directory | `dist` |

   [Vercel build settings](https://vercel.com/docs/builds/configure-a-build) · [Vercel Node.js versions](https://vercel.com/docs/functions/runtimes/node-js/node-js-versions)

3. In the Vercel project’s environment variables, set **`VITE_API_BASE_URL`** for **Production** to your Railway HTTPS API origin. For example, use `https://YOUR-BACKEND.up.railway.app` with no `/api`, `/api/v1`, or trailing slash. The frontend already adds the API paths. This is the only app value Vercel needs. Keep the database and mail credentials and the signing and encryption keys in Railway.
4. Deploy and copy your stable **production** Vercel domain from the project’s Domains page. If you add or change `VITE_API_BASE_URL` later, redeploy the frontend so Vite picks it up at build time. Point any Preview deployments at a separate backend if you choose to enable them. [Vercel environment variables](https://vercel.com/docs/environment-variables)

## 7. Connect the live domains and verify the workflows

1. Update both `SECURITY_CORS_ALLOWED_ORIGINS` and `CERTIFICATE_PUBLIC_ORIGIN` in the Railway backend to the real Vercel production origin. Use the full `https://` origin with no slash or pathname. Apply the staged changes and redeploy. If you use a custom domain, use it for certificate links. Download previously issued certificates again to regenerate QR codes with the deployed origin.
2. Confirm the Railway API returns readiness `UP`. Then check that it accepts preflight requests from the deployed frontend. Substitute both real origins.

   ```powershell
   $api = 'https://YOUR-BACKEND.up.railway.app'
   $site = 'https://YOUR-PROJECT.vercel.app'
   curl.exe -i "$api/actuator/health/readiness"
   curl.exe -i -X OPTIONS "$api/api/v1/auth/login" `
     -H "Origin: $site" `
     -H 'Access-Control-Request-Method: POST' `
     -H 'Access-Control-Request-Headers: content-type,x-correlation-id'
   ```

   Look for a successful response and `Access-Control-Allow-Origin` equal to your Vercel origin. In the browser’s Network tab, API requests should target the Railway hostname.
3. In a private browser window, sign in with the secured super-admin account. Open Career Progression and Government MIS, and verify that the state and district lists load. Check provider and employer access with authorized demo accounts you control.
4. Use an email you control to verify delivery from the deployed Vercel app. Confirm an actual OTP arrives for each flow. The backend readiness check covers the application and database.

   - **Trainee registration:** Request a code. Use **Resend** when the cooldown ends. Confirm both messages arrive, the first code is rejected, and the new code completes registration.
   - **Forgot password:** Request a code for the test account, verify it, and choose a new password. Confirm the new password signs in and the old password is rejected.

   OTP attempts are rate-limited. If users share one limit behind the edge, review trusted proxy handling before public use. The OTP code reads the servlet remote address, so only use Railway’s documented client address header through a trusted proxy configuration. [Railway request headers](https://docs.railway.com/networking/public-networking/specs-and-limits) · [Spring Boot trusted proxy configuration](https://docs.spring.io/spring-boot/3.4/how-to/webserver.html)
5. Refresh a deep link such as `/forgot-password`. Scan a newly downloaded certificate QR from a phone and open it in an incognito window. Share a trainee profile card using its public link and open it while signed out. If you migrated uploaded documents, verify that an authorized reviewer can open a synthetic uploaded document after redeployment.

## Troubleshooting

| Symptom | Where to check |
| --- | --- |
| Railway build cannot find `pom.xml` or the JAR | Root directory `/backend`, Railpack, Java 17, and the Maven build command. Verify the JAR version in `backend/pom.xml` if it changes. |
| Railway health check fails with missing tables or columns | Check `DB_NAME`, the private host and port, and the schema of the imported `SIH26135` catalog. Apply the missing migrations as the MySQL admin. |
| Startup rejects `MOCK` or `DEMO` | Set `COMMUNICATION_PROVIDER_MODE=LIVE` on the backend and redeploy. |
| Frontend login fails with a CORS error | Compare the browser origin to `SECURITY_CORS_ALLOWED_ORIGINS` exactly. Check `VITE_API_BASE_URL` and redeploy the service whose settings changed. |
| Sign-in page opens but other routes 404 on refresh | Check that `frontend/vercel.json` is committed and that Vercel’s Root Directory is `frontend`. |
| OTP email is unavailable or missing | Verify all four `GMAIL_API_*` values are configured on the Railway backend and apply the changes. Check backend logs for the Google request stage and HTTP status. OAuth `400` or `401` during token exchange can mean the refresh token expired, was revoked, or belongs to a different OAuth client. Gmail send `403` can indicate a disabled API, missing `gmail.send` scope, permission issue, or Google quota. If Gmail accepted the email, check Spam and confirm the address. [Google token expiration](https://developers.google.com/identity/protocols/oauth2#expiration) · [Gmail API errors](https://developers.google.com/workspace/gmail/api/guides/handle-errors) |
| Registration temporarily returns `503` | Check the backend logs for an HTTPS delivery error. If the request was transiently unavailable, wait for the 60-second resend cooldown and request a fresh code. Use the latest code. |
| A previous upload will not decrypt | Verify the deployed `SIH_TRAINEE_DOCUMENT_KEY` matches the key that encrypted it. |
| A QR code opens localhost or an obsolete URL | Set `CERTIFICATE_PUBLIC_ORIGIN` to the stable public frontend origin, redeploy the API and download a fresh PDF. Copy trainee profile links from the public frontend. |

For updates, back up the Railway database before applying migrations. Deploy the API and frontend from a compatible commit. A Railway or Vercel code rollback does not roll back database changes. Keep automated database tests on `SIH26135_TEST`.

## Optional Communication Center queue setup

Registration and password reset use their own code tables from phases 47 and 48. The Communication Center uses three separate dispatch tables. Check the production database as its administrator before using the queue.

```sql
USE sih26135;
SHOW TABLES LIKE 'communication_dispatch_jobs';
SHOW TABLES LIKE 'communication_dispatch_attempts';
SHOW TABLES LIKE 'communication_rate_limit_events';
SHOW COLUMNS FROM communication_dispatch_jobs LIKE 'lease_version';
```

If the three tables and `lease_version` are already present, you can enable the worker. If the tables are missing, run the following as the database administrator with the imported catalog selected. The DDL follows the repository’s [test-catalog queue migration](backend/src/main/java/in/gov/sih/sih26135/communication/migration/CommunicationDispatchQueueMigration.java), which only runs automatically against `SIH26135_TEST`.

```sql
CREATE TABLE IF NOT EXISTS communication_dispatch_jobs (
  job_id BIGINT UNSIGNED AUTO_INCREMENT PRIMARY KEY,
  idempotency_key VARCHAR(64) UNIQUE NOT NULL,
  trainee_id BIGINT UNSIGNED NOT NULL,
  training_provider_id BIGINT UNSIGNED NULL,
  channel_id BIGINT UNSIGNED NOT NULL,
  purpose_id BIGINT UNSIGNED NOT NULL,
  template_code VARCHAR(64) NOT NULL,
  template_parameters_json TEXT NULL,
  job_status VARCHAR(32) NOT NULL DEFAULT 'PENDING',
  attempt_count INT NOT NULL DEFAULT 0,
  max_attempts INT NOT NULL DEFAULT 3,
  delivery_mode VARCHAR(16) NOT NULL DEFAULT 'DEMO',
  initiated_by_user_id BIGINT UNSIGNED NULL,
  initiated_by_service VARCHAR(64) NULL,
  tenant_scope_type VARCHAR(32) NULL,
  scheduled_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  lease_version INT UNSIGNED NOT NULL DEFAULT 1,
  locked_at DATETIME NULL,
  locked_by VARCHAR(64) NULL,
  communication_log_id BIGINT UNSIGNED NULL,
  last_error_code VARCHAR(64) NULL,
  last_error_message VARCHAR(500) NULL,
  dead_letter_reason VARCHAR(500) NULL,
  dead_lettered_at DATETIME NULL,
  created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  updated_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  INDEX idx_cdj_status_sched (job_status, scheduled_at),
  INDEX idx_cdj_trainee (trainee_id),
  INDEX idx_cdj_provider (training_provider_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE IF NOT EXISTS communication_dispatch_attempts (
  attempt_id BIGINT UNSIGNED AUTO_INCREMENT PRIMARY KEY,
  job_id BIGINT UNSIGNED NOT NULL,
  attempt_number INT NOT NULL,
  attempt_status VARCHAR(32) NOT NULL,
  provider_name VARCHAR(64) NULL,
  provider_message_id VARCHAR(64) NULL,
  error_code VARCHAR(64) NULL,
  error_message VARCHAR(500) NULL,
  attempted_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  completed_at DATETIME NULL,
  INDEX idx_cda_job (job_id),
  INDEX idx_cda_provider_msg (provider_message_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE IF NOT EXISTS communication_rate_limit_events (
  event_id BIGINT UNSIGNED AUTO_INCREMENT PRIMARY KEY,
  limiter_key VARCHAR(128) NOT NULL,
  event_type VARCHAR(32) NOT NULL,
  created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  INDEX idx_crle_key_time (limiter_key, created_at)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;
```

For an older existing queue table, run the following only if `SHOW COLUMNS` confirmed that `lease_version` is missing.

```sql
ALTER TABLE communication_dispatch_jobs
  ADD COLUMN lease_version INT UNSIGNED NOT NULL DEFAULT 1 AFTER scheduled_at;
```

Set `COMMUNICATION_QUEUE_WORKER_ENABLED=false` while queue setup is pending. Once the tables exist, set it to `true`, redeploy, and test configured channels with a consenting test recipient. The Communication Center has separate providers. To send queued notification emails over HTTPS, configure the existing SendGrid adapter with `COMMUNICATION_EMAIL_PROVIDER_TYPE=SENDGRID`, `SENDGRID_API_KEY`, and `SENDGRID_FROM_EMAIL`. SMS and WhatsApp use their own provider variables. The optional SMTP notification adapter requires Railway Pro or above. [Railway outbound networking](https://docs.railway.com/networking/outbound-networking)
