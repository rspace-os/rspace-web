import React from "react";

const CompareDialog = React.lazy(() => import("./CompareDialog"));

/**
 * Loads the compare dialog, and its data grid, only when the first
 * OPEN_COMPARE_DIALOG event fires. The ids of that first event are passed to
 * the loaded dialog, which then listens for later events itself.
 */
export default function LazyCompareDialog(): React.ReactNode {
  const [initialIds, setInitialIds] = React.useState<ReadonlyArray<string> | null>(null);

  React.useEffect(() => {
    if (initialIds) return;
    const handler = (event: Event) => {
      // @ts-expect-error the event will have this detail
      // eslint-disable-next-line @typescript-eslint/no-unsafe-member-access
      setInitialIds(event.detail.ids as Array<string>);
    };
    window.addEventListener("OPEN_COMPARE_DIALOG", handler);
    return () => {
      window.removeEventListener("OPEN_COMPARE_DIALOG", handler);
    };
  }, [initialIds]);

  if (!initialIds) return null;
  return (
    <React.Suspense fallback={null}>
      <CompareDialog initialIds={initialIds} />
    </React.Suspense>
  );
}
