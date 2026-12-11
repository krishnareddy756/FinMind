import React from 'react';
import { NavLink, Outlet, useNavigate } from 'react-router';
import { useAuth } from '../../features/auth/useAuth';
import { PRIMARY_NAV_ITEMS } from './navItems';

export const AppShell: React.FC = () => {
  const { user, logout } = useAuth();
  const navigate = useNavigate();

  const handleLogout = async () => {
    await logout();
    navigate('/login', { replace: true });
  };

  return (
    <div className="fm-shell">
      <aside className="fm-sidebar" aria-label="Primary navigation">
        <div className="fm-brand">
          <span className="fm-brand-mark" aria-hidden="true">
            FM
          </span>
          <div>
            <span className="fm-brand-title">FinMind</span>
            <span className="fm-brand-sub">Personal Finance Intelligence</span>
          </div>
        </div>

        <nav aria-label="Desktop workspace navigation">
          <ul className="fm-nav-list">
            {PRIMARY_NAV_ITEMS.map((item) => (
              <li key={item.to}>
                <NavLink to={item.to} className="fm-nav-link">
                  {item.label}
                </NavLink>
              </li>
            ))}
          </ul>
        </nav>

        <footer className="fm-sidebar-footer">
          Read-only personal finance analytics. No trade execution or investment advice.
        </footer>
      </aside>

      <div className="fm-main-column">
        <header className="fm-topbar">
          <div style={{ display: 'flex', alignItems: 'center', gap: 12 }}>
            <strong style={{ fontSize: '0.96rem' }}>FinMind Workspace</strong>
            <span className="fm-badge-readonly">Read-Only Analytics · INR Default</span>
          </div>

          {user ? (
            <div style={{ display: 'flex', alignItems: 'center', gap: 12 }}>
              <span style={{ fontSize: '0.86rem', color: 'var(--fm-text-muted)' }}>
                {user.profile.displayName} ({user.email})
              </span>
              <button type="button" className="fm-btn fm-btn-outline" onClick={handleLogout}>
                Sign out
              </button>
            </div>
          ) : null}
        </header>

        <main className="fm-content">
          <Outlet />
        </main>
      </div>

      <nav className="fm-mobile-nav" aria-label="Mobile navigation">
        {PRIMARY_NAV_ITEMS.map((item) => (
          <NavLink key={item.to} to={item.to} className="fm-mobile-link">
            {item.shortLabel}
          </NavLink>
        ))}
      </nav>
    </div>
  );
};
