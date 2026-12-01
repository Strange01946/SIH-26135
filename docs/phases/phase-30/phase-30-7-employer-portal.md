# Phase 30.7 Employer portal

Employers can review their registration details, publish vacancies, manage recruitment, and record joining, pay changes and exits.

## Backend contracts

The employer APIs sit under `/api/v1/employer`. The session determines the employer. Each list uses zero-based pagination and each case action checks ownership on the server.

| Screen | Methods and paths | Behavior |
| --- | --- | --- |
| Employer console | `GET /profile` | Returns the signed-in employer’s company name, CIN or registration number, GSTIN, contact details, state, district, username and account email. |
| Vacancy catalog | `GET /reference-data`, `GET /skills?search=`, `GET /job-postings`, `POST /job-postings` | Job role, qualification, district, pay frequency, and skill level come from backend reference data. Publishing records an open job posting and its required skills in one transaction. |
| Candidate placements | `GET /placements`, `POST /placements/{placementId}/confirm` | The form records job role, actual joining date, offered pay, and pay frequency. The existing placement workflow creates the employment spell and starting-wage observation at month zero. |
| Employment records | `GET /employments`, `POST /employments/{id}/changes`, `POST /employments/{id}/pay`, `POST /employments/{id}/exit` | Authorized employers manage their recorded jobs. |

An employer account needs an active employer profile and the placement or employment permission for the action. The former verification inbox redirects to the employer console. Historical verification records are retained. Retention metrics use employment dates and eligibility rules in the reporting layer.

## Verification

- `registration.spec.mjs` checks that details entered at registration appear on the console after approval.
- `workflows.spec.mjs` checks employer scope and rejects retired verification actions.
- `recruitment.spec.mjs` and `employment-intake.spec.mjs` check hiring and how the resulting employment records reach MIS.
