import { Component, type ErrorInfo, type ReactNode } from 'react';

interface State { error: Error | null }

export class ErrorBoundary extends Component<{ children: ReactNode }, State> {
  state: State = { error: null };

  static getDerivedStateFromError(error: Error): State { return { error }; }

  componentDidCatch(error: Error, info: ErrorInfo) {
    console.error('Unhandled UI error', error.message, info.componentStack);
  }

  render() {
    if (!this.state.error) return this.props.children;
    return (
      <div role="alert" className="flex min-h-screen flex-col items-center justify-center gap-4 bg-paper px-6 text-center">
        <h1 className="font-display text-[36px]">Something broke.</h1>
        <div className="red-rule" />
        <p className="max-w-md text-[15px] text-steel">The page hit an unexpected error. Reload to continue. If it happens again, tell the Founder what you were doing.</p>
        <button type="button" className="h-10 rounded-[6px] bg-mkh-red px-4 font-semibold text-paper" onClick={() => window.location.reload()}>Reload</button>
      </div>
    );
  }
}
