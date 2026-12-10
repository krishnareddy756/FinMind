import React from 'react';

interface ErrorBoundaryState {
  hasError: boolean;
  message: string;
}

export class ErrorBoundary extends React.Component<
  { children: React.ReactNode },
  ErrorBoundaryState
> {
  constructor(props: { children: React.ReactNode }) {
    super(props);
    this.state = { hasError: false, message: '' };
  }

  static getDerivedStateFromError(error: Error): ErrorBoundaryState {
    return {
      hasError: true,
      message: error.message || 'An unexpected interface error occurred.',
    };
  }

  render(): React.ReactNode {
    if (this.state.hasError) {
      return (
        <main className="fm-content" role="alert">
          <div className="fm-state-box fm-state-error">
            <h1 style={{ marginTop: 0 }}>Something went wrong</h1>
            <p>{this.state.message}</p>
            <button
              type="button"
              className="fm-btn"
              onClick={() => this.setState({ hasError: false, message: '' })}
            >
              Reset View
            </button>
          </div>
        </main>
      );
    }
    return this.props.children;
  }
}
