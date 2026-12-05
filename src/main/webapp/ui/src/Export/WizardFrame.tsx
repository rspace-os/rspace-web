import { faSpinner } from "@fortawesome/free-solid-svg-icons/faSpinner";
import { FontAwesomeIcon } from "@fortawesome/react-fontawesome";
import Button from "@mui/material/Button";
import DialogActions from "@mui/material/DialogActions";
import DialogContent from "@mui/material/DialogContent";
import Divider from "@mui/material/Divider";
import MobileStepper from "@mui/material/MobileStepper";
import type React from "react";
import { Suspense } from "react";
import { useTranslation } from "react-i18next";
import LoadingFade from "../components/LoadingFade";

type WizardFrameArgs = {
  // the content of the current pane
  children: React.ReactNode;
  loading: boolean;
  steps: number;
  activeStep: number;
  isFirstPane: boolean;
  // the last pane's next button reads Export rather than Next
  isLastPane: boolean;
  nextDisabled: boolean;
  onCancel: () => void;
  onBack: () => void;
  onNext: () => void;
};

/**
 * The frame around the export wizard's current pane: the pane's content,
 * followed by the buttons that cancel the export and move between the panes.
 */
export default function WizardFrame({
  children,
  loading,
  steps,
  activeStep,
  isFirstPane,
  isLastPane,
  nextDisabled,
  onCancel,
  onBack,
  onNext,
}: WizardFrameArgs): React.ReactNode {
  const { t } = useTranslation("common");
  return (
    <>
      <DialogContent>
        <Suspense fallback={<FontAwesomeIcon icon={faSpinner} spin size="3x" />}>{children}</Suspense>
      </DialogContent>
      <LoadingFade loading={loading} />
      <DialogActions>
        <Button size="small" onClick={onCancel}>
          {t("actions.cancel")}
        </Button>
        <Divider orientation="vertical" sx={{ height: "2em" }} />
        <MobileStepper
          sx={{
            m: -1,
            ml: "0 !important",
            flexGrow: 1,
            background: "transparent",
            pl: 0,
          }}
          steps={steps}
          position="static"
          activeStep={activeStep}
          backButton={
            <Button size="small" data-test-id="createGroupBackButton" onClick={onBack} disabled={isFirstPane}>
              {t("actions.back")}
            </Button>
          }
          nextButton={
            <Button size="small" data-test-id="createGroupNextButton" onClick={onNext} disabled={nextDisabled}>
              {isLastPane ? t("actions.export") : t("actions.next")}
            </Button>
          }
        />
      </DialogActions>
    </>
  );
}
