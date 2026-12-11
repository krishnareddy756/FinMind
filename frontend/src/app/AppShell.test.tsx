import { render, screen, waitFor } from '@testing-library/react';
import { MemoryRouter } from 'react-router';
import { afterEach, describe, expect, it, vi } from 'vitest';
import { AppRoutes } from './router';
import { AuthProvider } from '../features/auth/AuthContext';
import { ErrorBoundary } from '../shared/components/ErrorBoundary';
import { setInMemoryAccessToken } from '../shared/api/httpClient';

function BrokenComponent(): never {
  throw new Error('Simulated UI failure');
}

const mockAuthenticatedRefreshResponse = {
  accessToken: 'mock.jwt.token',
  tokenType: 'Bearer',
  expiresInSeconds: 900,
  sessionId: '01941234-5678-7abc-8def-1234567890ab',
  user: {
    userId: '01941234-5678-7abc-8def-1234567890aa',
    email: 'priya@finmind.test',
    emailVerified: true,
    accountStatus: 'ACTIVE',
    profile: {
      userId: '01941234-5678-7abc-8def-1234567890aa',
      displayName: 'Priya Sharma',
      locale: 'en-IN',
      timeZone: 'Asia/Kolkata',
      preferredCurrency: 'INR',
      version: 0,
    },
  },
};

afterEach(() => {
  vi.restoreAllMocks();
  setInMemoryAccessToken(null);
});

describe('FinMind Application Shell & Routing', () => {
  it('renders FinMind branding, read-only badge, user info, and navigation when authenticated', async () => {
    vi.spyOn(globalThis, 'fetch').mockResolvedValueOnce(
      new Response(JSON.stringify(mockAuthenticatedRefreshResponse), {
        status: 200,
        headers: { 'Content-Type': 'application/json' },
      }),
    );

    render(
      <AuthProvider>
        <MemoryRouter initialEntries={['/overview']}>
          <AppRoutes />
        </MemoryRouter>
      </AuthProvider>,
    );

    await waitFor(() => {
      expect(screen.getByRole('heading', { name: 'Financial Overview' })).toBeInTheDocument();
    });
    expect(screen.getByText('FinMind')).toBeInTheDocument();
    expect(screen.getByText(/Read-Only Analytics/i)).toBeInTheDocument();
    expect(screen.getByText(/Priya Sharma/)).toBeInTheDocument();
    expect(screen.getByRole('button', { name: 'Sign out' })).toBeInTheDocument();
    expect(screen.getByRole('navigation', { name: 'Desktop workspace navigation' })).toBeVisible();
    expect(screen.getByRole('navigation', { name: 'Mobile navigation' })).toBeInTheDocument();
  });

  it('renders NotFoundPage for unknown protected routes when authenticated', async () => {
    vi.spyOn(globalThis, 'fetch').mockResolvedValueOnce(
      new Response(JSON.stringify(mockAuthenticatedRefreshResponse), {
        status: 200,
        headers: { 'Content-Type': 'application/json' },
      }),
    );

    render(
      <AuthProvider>
        <MemoryRouter initialEntries={['/non-existent-route']}>
          <AppRoutes />
        </MemoryRouter>
      </AuthProvider>,
    );

    await waitFor(() => {
      expect(screen.getByRole('heading', { name: 'Page not found' })).toBeInTheDocument();
    });
    expect(screen.getByRole('link', { name: 'Return to Overview' })).toHaveAttribute(
      'href',
      '/overview',
    );
  });

  it('catches rendering failures cleanly inside ErrorBoundary', () => {
    const spy = vi.spyOn(console, 'error').mockImplementation(() => {});
    render(
      <ErrorBoundary>
        <BrokenComponent />
      </ErrorBoundary>,
    );

    expect(screen.getByRole('alert')).toHaveTextContent('Something went wrong');
    expect(screen.getByRole('alert')).toHaveTextContent('Simulated UI failure');
    spy.mockRestore();
  });
});
