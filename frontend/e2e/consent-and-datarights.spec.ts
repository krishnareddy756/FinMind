import { expect, test } from '@playwright/test';

const MAILPIT_API = 'http://127.0.0.1:8025/api/v1';
const STRONG_PASSWORD = 'FinMind#Consent2026!';

interface MailpitSummary {
  ID: string;
  To: Array<{ Address: string }>;
}

interface MailpitListResponse {
  messages?: MailpitSummary[];
}

interface MailpitDetailResponse {
  Text?: string;
}

async function fetchVerificationUrl(email: string): Promise<string> {
  for (let attempt = 0; attempt < 25; attempt += 1) {
    const listResp = await fetch(`${MAILPIT_API}/messages`);
    if (listResp.ok) {
      const list = (await listResp.json()) as MailpitListResponse;
      const match = (list.messages ?? []).find((m) =>
        m.To.some((r) => r.Address.toLowerCase() === email.toLowerCase()),
      );
      if (match) {
        const detailResp = await fetch(`${MAILPIT_API}/message/${match.ID}`);
        const detail = (await detailResp.json()) as MailpitDetailResponse;
        const linkMatch = detail.Text?.match(/http:\/\/localhost:5173\/verify-email\?token=[^\s]+/);
        if (linkMatch) {
          return linkMatch[0];
        }
      }
    }
    await new Promise((resolve) => setTimeout(resolve, 400));
  }
  throw new Error(`Verification email for ${email} did not arrive in Mailpit`);
}

test.describe('FinMind M3 Live Browser E2E (Gateway + Identity + Consent + RabbitMQ + Postgres)', () => {
  test('connected accounts gate, explicit read-only consent grant/history/revoke dialog, and gated data export/deletion tracking', async ({
    page,
  }) => {
    const email = `pw.m3.${Date.now()}@finmind.test`;

    // 1. Register, verify via Mailpit, and sign in (confirms M2 flows remain intact)
    await page.goto('/register');
    await page.getByLabel('Full name').fill('M3 Governance User');
    await page.getByLabel('Email address').fill(email);
    await page.getByLabel('Password').fill(STRONG_PASSWORD);
    await page.getByRole('checkbox').check();
    await page.getByRole('button', { name: 'Create account' }).click();
    await expect(page).toHaveURL(/\/verify-pending\?email=/);

    const verifyUrl = await fetchVerificationUrl(email);
    await page.goto(verifyUrl);
    await expect(page.getByText(/Email verified!/i)).toBeVisible();
    await page.getByRole('link', { name: 'Continue to Sign in' }).click();

    await page.getByLabel('Email address').fill(email);
    await page.getByLabel('Password').fill(STRONG_PASSWORD);
    await page.getByRole('button', { name: 'Sign in' }).click();
    await expect(page).toHaveURL(/\/overview$/);

    // 2. Navigate to /settings (M3 Consent, Connected Accounts & Data Rights UI)
    await page.getByRole('link', { name: 'Settings' }).first().click();
    await expect(page).toHaveURL(/\/settings$/);
    await expect(
      page.getByRole('heading', { name: 'Connected Accounts, Consents & Data Rights' }),
    ).toBeVisible();

    // 3. Connected Accounts shows INDmoney gated with NO active Connect button (DEC-14)
    await expect(page.getByText(/Gated — Pending Provider Approval/i)).toBeVisible();
    await expect(page.getByRole('button', { name: /connect indmoney/i })).toHaveCount(0);

    // 4. Grant explicit read-only consent -> persists in consent_audit_db and records GRANTED history
    await page.getByLabel(/I explicitly grant read-only consent/i).check();
    await page.getByRole('button', { name: 'Grant read-only consent' }).click();
    await expect(page.getByText(/Read-only consent recorded/i)).toBeVisible();
    await expect(page.getByRole('cell', { name: 'GRANTED' })).toBeVisible();

    // 5. Revoke consent via accessible confirmation dialog -> REVOKED + REVOKED_BY_USER history
    await page.getByRole('button', { name: 'Revoke consent', exact: true }).click();
    await expect(page.getByRole('dialog')).toBeVisible();
    await page.getByRole('button', { name: 'Confirm revoke consent' }).click();
    await expect(page.getByText(/Consent revoked/i)).toBeVisible();
    await expect(page.getByRole('cell', { name: 'REVOKED_BY_USER' })).toBeVisible();

    // 6. Register gated Data Export request (OQ-20 / OQ-22)
    await page.getByRole('button', { name: 'Request data export' }).click();
    await expect(page.getByText(/Execution Gated \(OQ-20, OQ-22\)/)).toBeVisible();

    // 7. Register gated Account Deletion request via confirmation dialog (OQ-21 / OQ-22)
    await page.getByLabel(/DELETE MY ACCOUNT/i).fill('DELETE MY ACCOUNT');
    await page.getByLabel('Current password').fill(STRONG_PASSWORD);
    await page.getByRole('button', { name: 'Request account deletion' }).click();
    await expect(page.getByRole('dialog')).toBeVisible();
    await page.getByRole('button', { name: 'Confirm deletion request' }).click();
    await expect(page.getByText(/Execution Gated \(OQ-21, OQ-22\)/)).toBeVisible();

    // 8. Zero browser token storage invariant preserved
    const storageLengths = await page.evaluate(() => ({
      local: window.localStorage.length,
      session: window.sessionStorage.length,
    }));
    expect(storageLengths.local).toBe(0);
    expect(storageLengths.session).toBe(0);
  });
});
