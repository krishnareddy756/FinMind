import React from 'react';
import { Link } from 'react-router';

export const NotFoundPage: React.FC = () => (
  <section className="fm-card" aria-labelledby="not-found-heading">
    <h1 id="not-found-heading" style={{ marginTop: 0 }}>
      Page not found
    </h1>
    <p style={{ color: 'var(--fm-text-muted)' }}>
      The requested FinMind view does not exist or has moved.
    </p>
    <Link to="/overview" className="fm-btn">
      Return to Overview
    </Link>
  </section>
);
