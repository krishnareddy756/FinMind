import { expect, test } from '@playwright/test';

const MAILPIT_API = 'http://127.0.0.1:8025/api/v1';
const STRONG_PASSWORD = 'FinMind#Budget2026!';

interface MailpitSummary {
  ID: string;
  To: Array<{ Address: string }>;
}

async function fetchVerificationUrl(email: string): Promise<string> {
  for (let attempt = 0; attempt < 25; attempt += 1) {
    const listResp = await fetch(`${MAILPIT_API}/messages`);
    if (listResp.ok) {
      const list = (await listResp.json()) as { messages?: MailpitSummary[] };
      const match = (list.messages ?? []).find((m) =>
        m.To.some((r) => r.Address.toLowerCase() === email.toLowerCase()),
      );
      if (match) {
        const detail = (await (await fetch(`${MAILPIT_API}/message/${match.ID}`)).json()) as {
          Text?: string;
        };
        const link = detail.Text?.match(/http:\/\/localhost:5173\/verify-email\?token=[^\s]+/);
        if (link) {
          return link[0];
        }
      }
    }
    await new Promise((resolve) => setTimeout(resolve, 400));
  }
  throw new Error(`Verification email for ${email} did not arrive in Mailpit`);
}

test.describe('FinMind M5 Live Browser E2E (Gateway + Expense budgets + Analytics + RabbitMQ + Redis)', () => {
  test('monthly budgets, deterministic utilization, spending analytics, gated savings rate and no browser token storage', async ({
    page,
  }) => {
    const email = `pw.m5.${Date.now()}@finmind.test`;
    const today = new Date().toISOString().slice(0, 10);

    await page.goto('/register');
    await page.getByLabel('Full name').fill('M5 Budget User');
    await page.getByLabel('Email address').fill(email);
    await page.getByLabel('Password').fill(STRONG_PASSWORD);
    await page.getByRole('checkbox').check();
    await page.getByRole('button', { name: 'Create account' }).click();
    await expect(page).toHaveURL(/\/verify-pending\?email=/);

    await page.goto(await fetchVerificationUrl(email));
    await expect(page.getByText(/Email verified!/i)).toBeVisible();
    await page.getByRole('link', { name: 'Continue to Sign in' }).click();
    await page.getByLabel('Email address').fill(email);
    await page.getByLabel('Password').fill(STRONG_PASSWORD);
    await page.getByRole('button', { name: 'Sign in' }).click();
    await expect(page).toHaveURL(/\/overview$/);

    await page.getByRole('link', { name: /Expenses/i }).first().click();
    await expect(page).toHaveURL(/\/expenses$/);

    // Record a 12,450.50 EXPENSE (Food is the first seeded category) dated today
    await page.getByLabel(/Amount \(positive decimal\)/i).fill('12450.50');
    await page.getByLabel(/Transaction date/i).fill(today);
    await page.getByLabel(/Merchant \/ counterparty/i).fill('Budget Test Grocer');
    await page.getByRole('button', { name: 'Add transaction' }).click();
    await expect(page.getByText(/Transaction recorded in your ledger/i)).toBeVisible();

    // Create an overall monthly budget of 10,000 -> over budget
    await page.getByRole('tab', { name: 'Monthly Budgets' }).click();
    await page.getByLabel(/Monthly limit amount/i).fill('10000.00');
    await page.getByRole('button', { name: 'Save budget' }).click();
    await expect(page.getByText('Monthly budget created.')).toBeVisible();
    await expect(page.getByText('Over Budget')).toBeVisible();
    await expect(page.getByText('124.51%')).toBeVisible();
    await expect(page.getByRole('progressbar').first()).toHaveAttribute('aria-valuenow', '100');
    await expect(page.getByText(/OQ-33/)).toBeVisible();

    // Analytics: deterministic summary, breakdown and gated savings-rate (never a fake 0%)
    await page.getByRole('tab', { name: 'Spending Analytics' }).click();
    await expect(page.getByTestId('summary-INR')).toBeVisible();
    await expect(page.getByText('₹12,450.50').first()).toBeVisible();
    await expect(page.getByText('Savings Rate (Gated — Pending OQ-26)')).toBeVisible();

    // Edit budget limit, then delete it with confirmation
    await page.getByRole('tab', { name: 'Monthly Budgets' }).click();
    await page.getByRole('button', { name: /Edit budget Overall/i }).click();
    await page.getByLabel(/Monthly limit amount/i).fill('20000.00');
    await page.getByRole('button', { name: 'Update budget' }).click();
    await expect(page.getByText('Monthly budget updated.')).toBeVisible();
    await expect(page.getByText('Within Limit')).toBeVisible();

    await page.getByRole('button', { name: /Delete budget Overall/i }).click();
    await page.getByRole('button', { name: 'Delete budget', exact: true }).click();
    await expect(page.getByText('Monthly budget deleted.')).toBeVisible();

    const storageLengths = await page.evaluate(() => ({
      local: window.localStorage.length,
      session: window.sessionStorage.length,
    }));
    expect(storageLengths.local).toBe(0);
    expect(storageLengths.session).toBe(0);
  });
});
