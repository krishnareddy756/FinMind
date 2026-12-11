import { expect, test } from '@playwright/test';

const MAILPIT_API = 'http://127.0.0.1:8025/api/v1';
const STRONG_PASSWORD = 'FinMind#Browser2026!';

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

async function fetchLatestVerificationUrlFromMailpit(
  email: string,
  minMessages = 1,
): Promise<string> {
  for (let attempt = 0; attempt < 25; attempt += 1) {
    const listResp = await fetch(`${MAILPIT_API}/messages`);
    if (listResp.ok) {
      const list = (await listResp.json()) as MailpitListResponse;
      const matches = (list.messages ?? []).filter((m) =>
        m.To.some((recipient) => recipient.Address.toLowerCase() === email.toLowerCase()),
      );
      if (matches.length >= minMessages) {
        const latest = matches[0];
        if (latest) {
          const detailResp = await fetch(`${MAILPIT_API}/message/${latest.ID}`);
          const detail = (await detailResp.json()) as MailpitDetailResponse;
          const linkMatch = detail.Text?.match(
            /http:\/\/localhost:5173\/verify-email\?token=[^\s]+/,
          );
          if (linkMatch) {
            return linkMatch[0];
          }
        }
      }
    }
    await new Promise((resolve) => setTimeout(resolve, 400));
  }
  throw new Error(
    `Expected at least ${minMessages} verification email(s) for ${email} in Mailpit within timeout`,
  );
}

test.describe('FinMind M2 Real Browser Authentication E2E (Live Gateway + Identity + Mailpit)', () => {
  test('unauthenticated protected-route redirect, Google OIDC disabled, legal links, and registration form validation', async ({
    page,
  }) => {
    // 1. Unauthenticated protected route redirects to /login; Google OIDC disabled (Gate 4)
    await page.goto('/overview');
    await expect(page).toHaveURL(/\/login$/);
    await expect(page.getByRole('heading', { name: 'Sign in to FinMind' })).toBeVisible();
    await expect(page.getByText(/Continue with Google/i)).toHaveCount(0);

    // 2. Navigate to /register, verify Google OIDC absent, verify real Terms & Privacy links (Gate 5)
    await page.getByRole('link', { name: 'Create an account' }).click();
    await expect(page).toHaveURL(/\/register$/);
    await expect(page.getByText(/Continue with Google/i)).toHaveCount(0);

    await page.getByRole('link', { name: 'Terms of Service' }).click();
    await expect(page).toHaveURL(/\/legal\/terms$/);
    await expect(page.getByRole('heading', { name: /Terms of Service/i })).toBeVisible();
    await page.getByRole('link', { name: /View Privacy Policy/i }).click();
    await expect(page).toHaveURL(/\/legal\/privacy$/);
    await expect(page.getByRole('heading', { name: /Privacy Policy/i })).toBeVisible();
    await page.getByRole('link', { name: 'Back to Registration' }).click();
    await expect(page).toHaveURL(/\/register$/);

    // 3. Registration form validation rejects weak password & missing ToS checkbox (Gate 2 & Gate 5)
    await page.getByLabel('Full name').fill('Playwright Validation User');
    await page.getByLabel('Email address').fill(`pw.val.${Date.now()}@finmind.test`);
    await page.getByLabel('Password').fill('weak');
    await page.getByRole('button', { name: 'Create account' }).click();
    await expect(page.getByText(/Password must be 12–128 characters/i)).toBeVisible();
    await expect(page.getByText(/must accept the Terms of Service/i)).toBeVisible();
  });

  test('full live lifecycle: registration, verification-pending, unverified login rejection, resend, Mailpit verification, wrong-password handling, login, protected route, zero storage, HttpOnly cookie, silent refresh, logout, and session-expired banner', async ({
    page,
    context,
  }) => {
    const email = `pw.${Date.now()}@finmind.test`;

    // 4. Successful registration -> redirects to Verification-Pending screen
    await page.goto('/register');
    await page.getByLabel('Full name').fill('Playwright Investor');
    await page.getByLabel('Email address').fill(email);
    await page.getByLabel('Password').fill(STRONG_PASSWORD);
    await page.getByRole('checkbox').check();
    await page.getByRole('button', { name: 'Create account' }).click();
    await expect(page).toHaveURL(/\/verify-pending\?email=/);
    await expect(page.getByRole('heading', { name: 'Check your email' })).toBeVisible();

    // 5. Unverified login rejected with 403 EMAIL_NOT_VERIFIED + resend CTA (Gate 3)
    await page.getByRole('link', { name: 'Sign in' }).click();
    await expect(page).toHaveURL(/\/login$/);
    await page.getByLabel('Email address').fill(email);
    await page.getByLabel('Password').fill(STRONG_PASSWORD);
    await page.getByRole('button', { name: 'Sign in' }).click();
    await expect(page.getByRole('alert')).toContainText(/Email verification is required/i);
    await page.getByRole('link', { name: 'Resend verification email' }).click();
    await expect(page).toHaveURL(/\/verify-pending\?email=/);

    // Resend verification email succeeds -> 202 uniform message and delivers fresh Mailpit link
    await page.getByRole('button', { name: 'Resend verification email' }).click();
    await expect(page.getByRole('status')).toContainText(/verification email has been sent/i);

    // 6. Email verification using live Mailpit SMTP capture (latest resent token)
    const verifyUrl = await fetchLatestVerificationUrlFromMailpit(email, 2);
    await page.goto(verifyUrl);
    await expect(page.getByText(/Email verified!/i)).toBeVisible();
    await page.getByRole('link', { name: 'Continue to Sign in' }).click();
    await expect(page).toHaveURL(/\/login$/);

    // 7. Authentication failure handling (wrong password -> uniform 401 INVALID_CREDENTIALS)
    await page.getByLabel('Email address').fill(email);
    await page.getByLabel('Password').fill('Wrong#Password99!');
    await page.getByRole('button', { name: 'Sign in' }).click();
    await expect(page.getByRole('alert')).toContainText(/Invalid email or password/i);

    // 8. Successful login -> Protected route access + zero tokens in localStorage/sessionStorage
    await page.getByLabel('Password').fill(STRONG_PASSWORD);
    await page.getByRole('button', { name: 'Sign in' }).click();
    await expect(page).toHaveURL(/\/overview$/);
    await expect(
      page.getByRole('heading', { name: 'Financial Overview', exact: true }),
    ).toBeVisible();
    await expect(page.getByText(`Playwright Investor (${email})`)).toBeVisible();

    const storageLengths = await page.evaluate(() => ({
      local: window.localStorage.length,
      session: window.sessionStorage.length,
    }));
    expect(storageLengths.local).toBe(0);
    expect(storageLengths.session).toBe(0);

    // Verify HttpOnly SameSite=Strict refresh cookie exists in browser jar and is invisible to JS
    const jsVisibleCookies = await page.evaluate(() => document.cookie);
    expect(jsVisibleCookies).not.toContain('finmind_refresh_token');
    const browserCookies = await context.cookies();
    const refreshCookie = browserCookies.find((c) => c.name === 'finmind_refresh_token');
    expect(refreshCookie).toBeDefined();
    expect(refreshCookie?.httpOnly).toBe(true);
    expect(refreshCookie?.sameSite).toBe('Strict');
    expect(refreshCookie?.path).toBe('/api/v1/auth');

    // 9. Silent refresh on hard page reload (clears JS memory, restores session via HttpOnly cookie + CSRF)
    await page.reload();
    await expect(page).toHaveURL(/\/overview$/);
    await expect(
      page.getByRole('heading', { name: 'Financial Overview', exact: true }),
    ).toBeVisible();
    await expect(page.getByText(`Playwright Investor (${email})`)).toBeVisible();

    // 10. Logout -> clears session, rejects protected route access, and renders session-expired banner
    await page.getByRole('button', { name: 'Sign out' }).click();
    await expect(page).toHaveURL(/\/login$/);

    // Attempt to re-enter protected route after logout -> immediately redirected to /login
    await page.evaluate(() => {
      window.history.pushState({}, '', '/overview');
      window.dispatchEvent(new PopStateEvent('popstate'));
    });
    await expect(page).toHaveURL(/\/login$/);

    // Session expiration notice renders cleanly on /login?reason=session_expired
    await page.evaluate(() => {
      window.history.pushState({}, '', '/login?reason=session_expired');
      window.dispatchEvent(new PopStateEvent('popstate'));
    });
    await expect(page.getByRole('status')).toContainText(/Your session has expired/i);
  });
});
