import Badge from "@mui/material/Badge";
import Box from "@mui/material/Box";
import Chip from "@mui/material/Chip";
import Grid from "@mui/material/Grid";
import Slide from "@mui/material/Slide";
import { useTheme } from "@mui/material/styles";
import visuallyHidden from "@mui/utils/visuallyHidden";
import { observer } from "mobx-react-lite";
import type React from "react";
import { useContext, useEffect, useId, useState } from "react";
import { useTranslation } from "react-i18next";
import { Heading } from "../../../components/DynamicHeadingLevel";
import ExpandCollapseIcon from "../../../components/ExpandCollapseIcon";
import IconButtonWithTooltip from "../../../components/IconButtonWithTooltip";
import RecordTypeIcon from "../../../components/RecordTypeIcon";
import FormSectionsContext, { type AllowedFormTypes } from "../../../stores/contexts/FormSections";
import type { GlobalId } from "../../../stores/definitions/BaseRecord";
import { preventEventBubbling } from "../../../util/Util";

export type FormSectionError = [Set<string>, React.Dispatch<React.SetStateAction<Set<string>>>];

export function useFormSectionError({
  editing,
  globalId,
}: {
  editing: boolean;
  globalId: GlobalId | null;
}): FormSectionError {
  const [errors, setErrors] = useState<Set<string>>(new Set());

  useEffect(() => {
    setErrors(new Set());
  }, [editing, globalId]);

  return [errors, setErrors];
}

export function setFormSectionError([errors, setErrors]: FormSectionError, error: string, value: boolean): void {
  if (value) {
    errors.add(error);
    setErrors(errors);
  } else {
    errors.delete(error);
    setErrors(errors);
  }
}

type StepperPanelHeaderArgs = {
  onToggle: (newOpen: boolean) => void;
  open: boolean;
  title: React.ReactNode;
  formSectionError?: FormSectionError;
  id: string;
  recordType: AllowedFormTypes;
  icon?: string;
};

function StepperPanelHeader_({
  onToggle,
  open,
  title,
  formSectionError,
  id,
  recordType,
  icon,
}: StepperPanelHeaderArgs): React.ReactNode {
  const { t } = useTranslation("inventory");
  const numberInErrorState = formSectionError ? formSectionError[0].size : 0;
  const showErrorIndicator = numberInErrorState > 0 && !open;
  const errorCountId = useId();
  const [allBtn, setAllBtn] = useState(false);
  const formSectionContext = useContext(FormSectionsContext);
  if (!formSectionContext) throw new Error("FormSectionContext is required by StepperPanel");
  const theme = useTheme();

  useEffect(() => {
    if (!allBtn) return;
    const timeout = setTimeout(() => setAllBtn(false), 5000);
    return () => clearTimeout(timeout);
  }, [allBtn]);

  return (
    <Box
      onClick={() => {
        onToggle(!open);
        setAllBtn(true);
      }}
      sx={{
        p: 1,
        backgroundColor: theme.palette.record[recordType].lighter,
      }}
    >
      <Grid container direction="row" spacing={1} sx={{ alignItems: "center" }}>
        <Grid>
          <IconButtonWithTooltip
            title={open ? t("formSections.collapseSection") : t("formSections.expandSection")}
            onClick={(e) => {
              e.stopPropagation();
              onToggle(!open);
              setAllBtn(true);
            }}
            size="small"
            aria-describedby={showErrorIndicator ? errorCountId : undefined}
            icon={
              <Badge
                badgeContent={numberInErrorState}
                color="error"
                invisible={open}
                slotProps={{
                  badge: {
                    sx: {
                      transitionDuration: window.matchMedia("(prefers-reduced-motion: reduce)").matches
                        ? "0s"
                        : "225ms",
                    },
                  },
                }}
              >
                <ExpandCollapseIcon open={open} />
              </Badge>
            }
          />
          {showErrorIndicator && (
            <Box component="span" id={errorCountId} sx={visuallyHidden}>
              {t("formSections.errorCount", { count: numberInErrorState })}
            </Box>
          )}
        </Grid>
        <Grid>
          <Heading
            variant="h6"
            id={id}
            sx={{
              wordBreak: "break-word",
              color: showErrorIndicator ? theme.palette.error.main : "initial",
            }}
          >
            {icon && (
              <RecordTypeIcon
                record={{
                  recordTypeLabel: "",
                  iconName: icon,
                }}
                color="black"
                style={{
                  transform: "scale(1)",
                  opacity: 0.8,
                  marginRight: theme.spacing(1),
                }}
              />
            )}
            {title}
          </Heading>
        </Grid>
        <Grid sx={{ flexGrow: 1 }}></Grid>
        <Grid>
          <Slide direction="left" in={allBtn}>
            <Chip
              label={open ? t("formSections.expandAll") : t("formSections.collapseAll")}
              onClick={preventEventBubbling(() => {
                formSectionContext.setAllExpanded(recordType, open);
              })}
            />
          </Slide>
        </Grid>
      </Grid>
    </Box>
  );
}

export const StepperPanelHeader = observer(StepperPanelHeader_);
