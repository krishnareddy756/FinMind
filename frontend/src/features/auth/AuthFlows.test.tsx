import { render, screen, waitFor } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { MemoryRouter } from 'react-router';
import { afterEach, describe, expect, it, vi } from 'vitest';
import { AppRoutes } from '../../app/router';
import { AuthProvider } from './AuthContext';
import {
  apiRequest,
  configureAuthInterceptors,
  getInMemoryAccessToken,
  setInMemoryAccessToken,
} from '../../shared/api/httpClient';

afterEach(() => {
  vi.restoreAllMocks();
  setInMemoryAccessToken(null);
  localStorage.clear();
  sessionStorage.clear();
});

const authTokenPayload = {
  accessToken: 'rs256.access.token',
  tokenType: 'Bearer',
  expiresInSeconds: 900,
  sessionId: '01941234-5678-7abc-8def-1234567890ab',
  user: {
    userId: '01941234-5678-7abc-8def-1234567890aa',
    email: 'ananya@finmind.test',
    emailVerified: true,
    accountStatus: 'ACTIVE',
    profile: {
      userId: '01941234-5678-7abc-8def-1234567890aa',
      displayName: 'Ananya Rao',
      locale: 'en-IN',
      timeZone: 'Asia/Kolkata',
      preferredCurrency: 'INR',
      version: 0,
    },
  },
};

describe('M2 Frontend Authentication Flows & Security Controls', () => {
  it('redirects unauthenticated users from protected routes to /login without showing Google OIDC', async () => {
    render(
      <AuthProvider skipInitialRefresh>
        <MemoryRouter initialEntries={['/overview']}>
          <AppRoutes />
        </MemoryRouter>
      </AuthProvider>,
    );

    expect(screen.getByRole('heading', { name: 'Sign in to FinMind' })).toBeInTheDocument();
    // Gate 4: Google OIDC disabled throughout M2
    expect(screen.queryByText(/Continue with Google/i)).not.toBeInTheDocument();
  });

  it('validates password policy & ToS acceptance on registration and links to real legal pages', async () => {
    const user = userEvent.setup();
    const fetchSpy = vi.spyOn(globalThis, 'fetch').mockResolvedValueOnce(
      new Response(
        JSON.stringify({
          userId: '01941234-5678-7abc-8def-1234567890aa',
          email: 'ananya@finmind.test',
          emailVerified: false,
          accountStatus: 'PENDING_VERIFICATION',
          profile: authTokenPayload.user.profile,
          createdAt: '2026-12-10T10:00:00Z',
        }),
        { status: 201, headers: { 'Content-Type': 'application/json' } },
      ),
    );

    render(
      <AuthProvider skipInitialRefresh>
        <MemoryRouter initialEntries={['/register']}>
          <AppRoutes />
        </MemoryRouter>
      </AuthProvider>,
    );

    expect(screen.getByRole('link', { name: 'Terms of Service' })).toHaveAttribute(
      'href',
      '/legal/terms',
    );
    expect(screen.getByRole('link', { name: 'Privacy Policy' })).toHaveAttribute(
      'href',
      '/legal/privacy',
    );

    // Submit weak password without ToS -> client validation blocks submit
    await user.type(screen.getByLabelText('Full name'), 'Ananya Rao');
    await user.type(screen.getByLabelText('Email address'), 'ananya@finmind.test');
    await user.type(screen.getByLabelText('Password'), 'weak');
    await user.click(screen.getByRole('button', { name: 'Create account' }));

    expect(screen.getByText(/Password must be 12–128 characters/i)).toBeInTheDocument();
    expect(screen.getByText(/must accept the Terms of Service/i)).toBeInTheDocument();
    expect(fetchSpy).not.toHaveBeenCalled();

    // Fix password and accept v1.0 Terms -> registers and redirects to verify-pending
    await user.clear(screen.getByLabelText('Password'));
    await user.type(screen.getByLabelText('Password'), 'FinMind#Secure2026!');
    await user.click(screen.getByRole('checkbox'));
    await user.click(screen.getByRole('button', { name: 'Create account' }));

    await waitFor(() => {
      expect(screen.getByRole('heading', { name: 'Check your email' })).toBeInTheDocument();
    });
  });

  it('keeps access token strictly in memory (never localStorage/sessionStorage) and logs out cleanly', async () => {
    const user = userEvent.setup();
    const fetchSpy = vi
      .spyOn(globalThis, 'fetch')
      .mockResolvedValueOnce(
        new Response(JSON.stringify(authTokenPayload), {
          status: 200,
          headers: { 'Content-Type': 'application/json' },
        }),
      )
      .mockResolvedValueOnce(new Response(null, { status: 204 }));

    render(
      <AuthProvider skipInitialRefresh>
        <MemoryRouter initialEntries={['/login']}>
          <AppRoutes />
        </MemoryRouter>
      </AuthProvider>,
    );

    await user.type(screen.getByLabelText('Email address'), 'ananya@finmind.test');
    await user.type(screen.getByLabelText('Password'), 'FinMind#Secure2026!');
    await user.click(screen.getByRole('button', { name: 'Sign in' }));

    await waitFor(() => {
      expect(screen.getByRole('heading', { name: 'Financial Overview' })).toBeInTheDocument();
    });

    expect(getInMemoryAccessToken()).toBe('rs256.access.token');
    expect(localStorage.length).toBe(0);
    expect(sessionStorage.length).toBe(0);

    await user.click(screen.getByRole('button', { name: 'Sign out' }));
    await waitFor(() => {
      expect(screen.getByRole('heading', { name: 'Sign in to FinMind' })).toBeInTheDocument();
    });
    expect(getInMemoryAccessToken()).toBeNull();

    // Verify CSRF header X-Requested-With sent on logout
    const logoutCall = fetchSpy.mock.calls[1];
    expect(logoutCall?.[0]).toContain('/api/v1/auth/logout');
    const logoutHeaders = logoutCall?.[1]?.headers as Headers;
    expect(logoutHeaders.get('X-Requested-With')).toBe('FinMind-SPA');
  });

  it('verifies email automatically from query token and shows verified CTA', async () => {
    vi.spyOn(globalThis, 'fetch').mockResolvedValueOnce(
      new Response(JSON.stringify({ emailVerified: true, verifiedAt: '2026-12-10T10:05:00Z' }), {
        status: 200,
        headers: { 'Content-Type': 'application/json' },
      }),
    );

    render(
      <AuthProvider skipInitialRefresh>
        <MemoryRouter initialEntries={['/verify-email?token=abc123456789012345678901234567890']}>
          <AppRoutes />
        </MemoryRouter>
      </AuthProvider>,
    );

    await waitFor(() => {
      expect(screen.getByText(/Email verified!/i)).toBeInTheDocument();
    });
    expect(screen.getByRole('link', { name: 'Continue to Sign in' })).toHaveAttribute(
      'href',
      '/login',
    );
  });

  it('collapses concurrent 401 responses into a single-flight silent refresh', async () => {
    let refreshCount = 0;
    configureAuthInterceptors({
      onRefresh: async () => {
        refreshCount += 1;
        await new Promise((r) => setTimeout(r, 20));
        setInMemoryAccessToken('fresh.rs256.token');
        return 'fresh.rs256.token';
      },
      onSessionExpired: vi.fn(),
    });

    vi.spyOn(globalThis, 'fetch').mockImplementation(async (_url, init) => {
      const headers = init?.headers as Headers;
      if (headers.get('Authorization') === 'Bearer fresh.rs256.token') {
        return new Response(JSON.stringify({ ok: true }), {
          status: 200,
          headers: { 'Content-Type': 'application/json' },
        });
      }
      return new Response(JSON.stringify({ errorCode: 'UNAUTHORIZED', status: 401 }), {
        status: 401,
        headers: { 'Content-Type': 'application/json' },
      });
    });

    setInMemoryAccessToken('expired.rs256.token');
    const [r1, r2, r3] = await Promise.all([
      apiRequest<{ ok: boolean }>('/api/v1/me/profile'),
      apiRequest<{ ok: boolean }>('/api/v1/me/sessions'),
      apiRequest<{ ok: boolean }>('/api/v1/me/profile'),
    ]);

    expect(r1.ok).toBe(true);
    expect(r2.ok).toBe(true);
    expect(r3.ok).toBe(true);
    expect(refreshCount).toBe(1);
  });
});
