import { Component, type ReactNode, Suspense } from "react";

class RenderNothingOnError extends Component<{ children: ReactNode }, { failed: boolean }> {
  state = { failed: false };

  static getDerivedStateFromError(): { failed: boolean } {
    return { failed: true };
  }

  render(): ReactNode {
    return this.state.failed ? null : this.props.children;
  }
}

/**
 * Renders nothing while the language preference loads or after it fails, so a language entry never takes its app bar
 * or page down with it.
 */
export default function QuietBoundary({ children }: { children: ReactNode }) {
  return (
    <RenderNothingOnError>
      <Suspense fallback={null}>{children}</Suspense>
    </RenderNothingOnError>
  );
}
