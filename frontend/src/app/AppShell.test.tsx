import { render, screen } from '@testing-library/react';
import { MemoryRouter } from 'react-router';
import { describe, expect, it, vi } from 'vitest';
import { AppRoutes } from './router';
import { ErrorBoundary } from '../shared/components/ErrorBoundary';

function BrokenComponent(): never {
  throw new Error('Simulated UI failure');
}

describe('FinMind Application Shell & Routing', () => {
  it('renders FinMind branding, read-only badge, and primary navigation items', () => {
    render(
      <MemoryRouter initialEntries={['/overview']}>
        <AppRoutes />
      </MemoryRouter>,
    );

    expect(screen.getByText('FinMind')).toBeInTheDocument();
    expect(screen.getByText(/Read-Only Analytics/i)).toBeInTheDocument();
    expect(screen.getByRole('heading', { name: 'Financial Overview' })).toBeInTheDocument();
    expect(screen.getByRole('navigation', { name: 'Desktop workspace navigation' })).toBeVisible();
    expect(screen.getByRole('navigation', { name: 'Mobile navigation' })).toBeInTheDocument();
  });

  it('renders NotFoundPage for unknown routes', () => {
    render(
      <MemoryRouter initialEntries={['/non-existent-route']}>
        <AppRoutes />
      </MemoryRouter>,
    );

    expect(screen.getByRole('heading', { name: 'Page not found' })).toBeInTheDocument();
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
