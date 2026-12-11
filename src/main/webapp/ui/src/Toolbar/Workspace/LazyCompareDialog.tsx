import Backdrop from "@mui/material/Backdrop";
import CircularProgress from "@mui/material/CircularProgress";
import React from "react";
import ErrorBoundary from "../../components/ErrorBoundary";
import i18n from "../../modules/common/i18n";

const loadCompareDialog = () => import("./CompareDialog");
const CompareDialog = React.lazy(loadCompareDialog);

/**
 * Loads the compare dialog, and its data grid, only when the first
 * OPEN_COMPARE_DIALOG event fires. While the module downloads, a progress
 * indicator shows and later events replace the requested ids, so the dialog
 * opens with the latest selection. The loaded dialog then listens for later
 * events itself.
 */
export default function LazyCompareDialog(): React.ReactNode {
  const [requestedIds, setRequestedIds] = React.useState<ReadonlyArray<string> | null>(null);
  const [moduleSettled, setModuleSettled] = React.useState(false);

  React.useEffect(() => {
    if (moduleSettled) return;
    const handler = (event: Event) => {
      // @ts-expect-error the event will have this detail
      // eslint-disable-next-line @typescript-eslint/no-unsafe-member-access
      setRequestedIds(event.detail.ids as Array<string>);
    };
    window.addEventListener("OPEN_COMPARE_DIALOG", handler);
    return () => {
      window.removeEventListener("OPEN_COMPARE_DIALOG", handler);
    };
  }, [moduleSettled]);

  const loadRequested = requestedIds !== null;
  React.useEffect(() => {
    if (!loadRequested) return;
    // A failed load also settles: rendering the lazy dialog then throws into the error boundary below.
    const settle = () => setModuleSettled(true);
    loadCompareDialog().then(settle, settle);
  }, [loadRequested]);

  if (!requestedIds) return null;
  if (!moduleSettled) {
    return (
      <Backdrop open sx={{ zIndex: (theme) => theme.zIndex.modal }}>
        <CircularProgress aria-label={i18n.t("common:loading")} />
      </Backdrop>
    );
  }
  return (
    // CompareDialog has its own error boundary, but it cannot catch a failure to load its own module.
    <ErrorBoundary message={i18n.t("workspace:toolbar.workspaceToolbar.featureLoadFailed")}>
      <React.Suspense fallback={null}>
        <CompareDialog initialIds={requestedIds} />
      </React.Suspense>
    </ErrorBoundary>
  );
}
