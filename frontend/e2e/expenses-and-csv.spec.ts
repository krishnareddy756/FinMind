import { expect, test } from '@playwright/test';

const MAILPIT_API = 'http://127.0.0.1:8025/api/v1';
const STRONG_PASSWORD = 'FinMind#Expense2026!';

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

test.describe('FinMind M4 Live Browser E2E (Gateway + Identity + Expense + Consent Audit + RabbitMQ + Postgres)', () => {
  test('manual 5-type ledger CRUD, custom category, two-step CSV upload/preview/dedup/rejection-ack/commit, and zero browser token storage', async ({
    page,
  }) => {
    const email = `pw.m4.${Date.now()}@finmind.test`;

    // 1. Register, verify email via Mailpit, and sign in
    await page.goto('/register');
    await page.getByLabel('Full name').fill('M4 Expense User');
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

    // 2. Navigate to /expenses
    await page.getByRole('link', { name: /Expenses/i }).first().click();
    await expect(page).toHaveURL(/\/expenses$/);
    await expect(
      page.getByRole('heading', { name: 'Transactions & CSV Statement Import' }),
    ).toBeVisible();

    // 3. Create custom category & manual transactions (EXPENSE + temporary EXPENSE to delete)
    await page.getByLabel('New custom category').fill('Specialty Coffee');
    await page.getByRole('button', { name: 'Create category' }).click();
    await expect(page.getByText(/Custom category "Specialty Coffee" created/i)).toBeVisible();

    await page.getByLabel(/Amount \(positive decimal\)/i).fill('450.00');
    await page.getByLabel(/Transaction date/i).fill('2026-11-10');
    await page.getByLabel(/Merchant \/ counterparty/i).fill('Blue Tokai Coffee');
    await page.getByLabel('Note', { exact: true }).fill('Flat white');
    await page.getByRole('button', { name: 'Add transaction' }).click();
    await expect(page.getByText(/Transaction recorded in your ledger/i)).toBeVisible();

    // Inspect details & edit note
    await page.getByRole('button', { name: 'View transaction Blue Tokai Coffee' }).click();
    await expect(page.getByRole('region', { name: 'Selected transaction details' })).toBeVisible();

    await page.getByRole('button', { name: 'Edit transaction Blue Tokai Coffee' }).click();
    await page.getByLabel('Note', { exact: true }).fill('Iced pour over');
    await page.getByRole('button', { name: 'Save transaction changes' }).click();
    await expect(page.getByText('Iced pour over')).toBeVisible();

    // Create & delete a temporary transaction via confirmation dialog
    await page.getByLabel(/Amount \(positive decimal\)/i).fill('99.00');
    await page.getByLabel(/Transaction date/i).fill('2026-11-11');
    await page.getByLabel(/Merchant \/ counterparty/i).fill('Temp Snack');
    await page.getByRole('button', { name: 'Add transaction' }).click();
    await expect(page.getByRole('cell', { name: 'Temp Snack', exact: true })).toBeVisible();

    await page.getByRole('button', { name: 'Delete transaction Temp Snack' }).click();
    await expect(page.getByRole('dialog')).toBeVisible();
    await page.getByRole('button', { name: 'Confirm delete' }).click();
    await expect(page.getByRole('cell', { name: 'Temp Snack', exact: true })).toHaveCount(0);

    // 4. Two-step CSV Upload -> Staging -> Mapping -> Preview -> Explicit Commit
    const csvContent = [
      'Date,Amount,Type,Category,Merchant,Note',
      '2026-11-10,450.00,EXPENSE,Food,Blue Tokai Coffee,Duplicate coffee',
      '15/11/2026,"1,850.50",EXPENSE,Food,Nature Basket,Weekly groceries',
      '20/11/2026,25000.00,SIP,SIP / Investment,Nifty 50 Index,Monthly SIP',
      'not-a-date,0,INVALID_FLOW,Food,Broken Row,Should be rejected',
    ].join('\n');

    await page.locator('#csv-file-input').setInputFiles({
      name: 'november-statement.csv',
      mimeType: 'text/csv',
      buffer: Buffer.from(csvContent, 'utf-8'),
    });
    await page.getByRole('button', { name: 'Upload CSV for staging' }).click();
    await expect(page.getByText('4 rows detected')).toBeVisible();

    // Verify staged rows are NOT in transaction ledger table yet (Nature Basket absent prior to commit!)
    await expect(
      page.getByRole('table', { name: 'User transactions' }).getByText('Nature Basket'),
    ).toHaveCount(0);

    await page.getByRole('button', { name: 'Validate & preview rows' }).click();
    await expect(page.getByText('Accepted: 2')).toBeVisible();
    await expect(page.getByText('Duplicates: 1')).toBeVisible();
    await expect(page.getByText('Rejected: 1')).toBeVisible();

    // Explicit commit button disabled until rejected row is acknowledged
    const commitBtn = page.getByRole('button', { name: 'Confirm & commit import' });
    await expect(commitBtn).toBeDisabled();
    await page.getByLabel(/I acknowledge that 1 rejected row/i).check();
    await expect(commitBtn).toBeEnabled();

    await commitBtn.click();
    await expect(page.getByText(/CSV import committed: 2 transaction\(s\) added/i)).toBeVisible();

    // Verify newly committed CSV transactions now appear in the user's ledger table!
    const ledgerTable = page.getByRole('table', { name: 'User transactions' });
    await expect(ledgerTable.getByText('Nature Basket')).toBeVisible();
    await expect(ledgerTable.getByText('Nifty 50 Index')).toBeVisible();

    // 5. Verify zero token leakage into browser storage
    const storageLengths = await page.evaluate(() => ({
      local: window.localStorage.length,
      session: window.sessionStorage.length,
    }));
    expect(storageLengths.local).toBe(0);
    expect(storageLengths.session).toBe(0);
  });
});
