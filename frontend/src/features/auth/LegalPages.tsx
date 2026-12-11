import React from 'react';
import { Link } from 'react-router';
import { CURRENT_TOS_VERSION } from './authApi';

export const TermsOfServicePage: React.FC = () => (
  <main className="fm-auth-wrapper">
    <article className="fm-card fm-legal-card" aria-labelledby="tos-title">
      <p className="fm-eyebrow">Draft Pre-Release Terms · Version {CURRENT_TOS_VERSION}</p>
      <h1 id="tos-title" style={{ marginTop: 4 }}>
        FinMind Platform Terms of Service (Draft — Pending Final Legal Sign-Off)
      </h1>
      <div className="fm-state-box fm-state-stale" role="note" style={{ marginBottom: 16 }}>
        <strong>Pre-Release Notice:</strong> This document reflects FinMind&apos;s approved product
        boundaries for development and testing. Final production legal wording remains pending
        formal legal/compliance review prior to public launch (<code>OQ-53</code>).
      </div>
      <ul>
        <li>
          <strong>Read-Only Analytics Only:</strong> FinMind provides personal expense tracking,
          read-only portfolio analytics (when enabled), attributed financial news, and educational
          AI summaries. FinMind never executes trades, transfers funds, or provides regulated
          buy/sell investment advice.
        </li>
        <li>
          <strong>Account Security &amp; Verification:</strong> Email verification is required prior
          to signing in and prior to connecting any future read-only financial integration.
        </li>
        <li>
          <strong>Versioned Acceptance:</strong> Accepting version{' '}
          <code>{CURRENT_TOS_VERSION}</code> records the version identifier and UTC acceptance
          timestamp on your account record.
        </li>
      </ul>
      <div style={{ marginTop: 20, display: 'flex', gap: 12 }}>
        <Link to="/register" className="fm-btn">
          Back to Registration
        </Link>
        <Link to="/legal/privacy" className="fm-link">
          View Privacy Policy ({CURRENT_TOS_VERSION})
        </Link>
      </div>
    </article>
  </main>
);

export const PrivacyPolicyPage: React.FC = () => (
  <main className="fm-auth-wrapper">
    <article className="fm-card fm-legal-card" aria-labelledby="privacy-title">
      <p className="fm-eyebrow">Draft Pre-Release Privacy Notice · Version {CURRENT_TOS_VERSION}</p>
      <h1 id="privacy-title" style={{ marginTop: 4 }}>
        FinMind Privacy Policy (Draft — Pending Final Legal Sign-Off)
      </h1>
      <div className="fm-state-box fm-state-stale" role="note" style={{ marginBottom: 16 }}>
        <strong>Pre-Release Notice:</strong> This summary documents FinMind&apos;s architectural
        privacy controls for development and testing. Final production privacy disclosures remain
        pending qualified Indian DPDP/legal review prior to launch (<code>OQ-53</code>).
      </div>
      <ul>
        <li>
          <strong>Strict User Isolation:</strong> Every financial record is isolated per user
          account inside service-owned PostgreSQL databases.
        </li>
        <li>
          <strong>Credential &amp; Token Protection:</strong> Passwords are hashed with Argon2id
          (never stored in plaintext). Refresh tokens are stored as SHA-256 hashes and delivered in{' '}
          <code>HttpOnly</code> cookies; access tokens live strictly in browser memory.
        </li>
        <li>
          <strong>Data Rights:</strong> FinMind is designed for auditable account data export and
          deletion (<code>IAM-06</code>), with explicit user consent required before connecting any
          external financial provider.
        </li>
      </ul>
      <div style={{ marginTop: 20, display: 'flex', gap: 12 }}>
        <Link to="/register" className="fm-btn">
          Back to Registration
        </Link>
        <Link to="/legal/terms" className="fm-link">
          View Terms of Service ({CURRENT_TOS_VERSION})
        </Link>
      </div>
    </article>
  </main>
);
