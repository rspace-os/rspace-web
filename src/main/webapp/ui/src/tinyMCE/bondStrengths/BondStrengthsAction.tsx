import Button from "@mui/material/Button";
import React from "react";
import { useTranslation } from "react-i18next";
import { useDeploymentProperty } from "@/hooks/api/useDeploymentProperty";
import * as FetchingData from "@/util/fetchingData";
import * as Parsers from "@/util/parsers";
import BondStrengthsDialog from "./BondStrengthsDialog";
import type { BondStrengthsDocumentContent, BondStrengthsInsertOutcome } from "./insertIntoDocument";

type BondStrengthsActionProps = {
  chemId: number;
  revision?: number;
  onInsert?: (content: BondStrengthsDocumentContent) => Promise<BondStrengthsInsertOutcome>;
};

/**
 * Keeps a failure while rendering the button or the dialog, such as a host without a
 * `QueryClientProvider`, to the button, so the chemistry card and its host stay on screen.
 */
class HideOnError extends React.Component<{ children: React.ReactNode }, { failed: boolean }> {
  state = { failed: false };

  static getDerivedStateFromError(): { failed: boolean } {
    return { failed: true };
  }

  componentDidCatch(error: unknown): void {
    console.warn("Bond strengths are not available", error);
  }

  render(): React.ReactNode {
    return this.state.failed ? null : this.props.children;
  }
}

function ActionWhenEnabled({ chemId, revision, onInsert }: BondStrengthsActionProps) {
  const enabled = FetchingData.getSuccessValue(useDeploymentProperty("chemistry.bondStrengths.enabled"))
    .flatMap(Parsers.isBoolean)
    .orElse(false);
  const [open, setOpen] = React.useState(false);
  const { t } = useTranslation("workspace");

  if (!enabled) return null;

  return (
    <>
      <Button size="small" variant="outlined" onClick={() => setOpen(true)} sx={{ m: 1 }}>
        {t("tinymce.bondStrengths.action")}
      </Button>
      <BondStrengthsDialog
        open={open}
        onClose={() => setOpen(false)}
        chemId={chemId}
        revision={revision}
        onInsert={onInsert}
      />
    </>
  );
}

/**
 * Needs a React Query `QueryClientProvider` above it. Shows nothing unless the
 * `chemistry.bondStrengths.enabled` deployment property is true.
 */
export default function BondStrengthsAction(props: BondStrengthsActionProps) {
  return (
    <HideOnError>
      <ActionWhenEnabled {...props} />
    </HideOnError>
  );
}
