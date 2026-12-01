import HistoryIcon from "@mui/icons-material/History";
import Autocomplete from "@mui/material/Autocomplete";
import Box from "@mui/material/Box";
import Button from "@mui/material/Button";
import Chip, { chipClasses } from "@mui/material/Chip";
import FormHelperText from "@mui/material/FormHelperText";
import IconButton from "@mui/material/IconButton";
import Stack from "@mui/material/Stack";
import TextField from "@mui/material/TextField";
import type React from "react";
import { lazy, Suspense, useState } from "react";
import { useTranslation } from "react-i18next";
import FilestoreIcon from "@/eln/gallery/FilestoreIcon";
import { useDeploymentProperty } from "@/hooks/api/useDeploymentProperty";
import type { FilestoreLinkTarget } from "@/stores/definitions/ExtraField";
import * as FetchingData from "@/util/fetchingData";
import * as Parsers from "@/util/parsers";
import Result from "@/util/result";
import { Heading, HeadingContext } from "../../../../components/DynamicHeadingLevel";
import RecordTypeIcon from "../../../../components/RecordTypeIcon";
import ElnRecordPicker from "./ElnRecordPicker";
import { iconForGlobalId } from "./iconForGlobalId";
import LinkTargetBrowser from "./LinkTargetBrowser";
import { filestoreTargetOf } from "./linkTarget";
import VersionLockDialog from "./VersionLockDialog";

const GalleryPicker = lazy(() => import("@/eln/gallery/picker"));

export interface LinkEditorProps {
  /** Current relation type (controlled). */
  relationType: string;
  onRelationTypeChange: (value: string) => void;
  /** Allowed relation types: a constrained list or the full DataCite set. */
  relationOptions: ReadonlyArray<string>;
  /**
   * When true the relation field accepts free text (extra-field links allow any
   * DataCite type); when false it is a constrained pick from `relationOptions`
   * (template-field links restrict to the template's allowed set).
   */
  relationFreeSolo: boolean;
  relationLabel: string;
  relationError?: boolean;
  relationHelperText?: string;

  /** Heading for the target group; defaults to "Target". */
  targetHeading?: string;
  /**
   * Whether the group headings descend one level. True only where the caller really renders a
   * heading above: the item and extra-field editors render a plain label in edit mode, so nesting
   * there would skip a level.
   */
  nestHeadings?: boolean;
  /** Current target Global ID (controlled). */
  targetGlobalId: string;
  /** Optional display name shown in the target chip ("GID — name"). */
  targetName?: string;
  /** Called for picks, typed edits, and clearing (globalId/name are "" when cleared). */
  onTargetChange: (globalId: string, name: string) => void;
  targetError: boolean;
  targetHelperText: string;

  /** A separate error shown under the target field (e.g. "select both …"). */
  validationMessage?: string;

  versionPin: number | null;
  onVersionPinChange: (versionPin: number | null) => void;
  /** Whether the version-pin affordance is enabled (caller owns target validity). */
  canPinVersion: boolean;

  /** The staged Filestore item target, shown in place of a Global ID target. */
  filestoreTarget?: FilestoreLinkTarget | null;
  /** The filestore's name, known right after a pick; without it the chip shows the path alone. */
  filestoreName?: string;
  /**
   * Called with a picked Filestore item, or with null when its chip is removed. Omit it to hide
   * "Browse filestores": a template's default link cannot target a filestore item.
   */
  onFilestoreTargetChange?: (target: FilestoreLinkTarget | null, filestoreName: string) => void;
}

/**
 * Its own component so that an editor without a filestore target (the template's) does not ask the
 * server whether filestores are switched on.
 */
function BrowseFilestores({
  onPick,
}: {
  onPick: (target: FilestoreLinkTarget, filestoreName: string) => void;
}): React.ReactNode {
  const { t } = useTranslation("inventory");
  const [pickerOpen, setPickerOpen] = useState(false);
  const filestoresEnabled = FetchingData.getSuccessValue(useDeploymentProperty("netfilestores.enabled"))
    .flatMap(Parsers.isBoolean)
    .flatMap(Parsers.isTrue)
    .orElse(false);
  if (!filestoresEnabled) return null;
  return (
    <>
      <Button size="small" variant="outlined" onClick={() => setPickerOpen(true)}>
        {t("fields.link.editor.browseFilestores")}
      </Button>
      {pickerOpen && (
        <Suspense fallback={null}>
          <GalleryPicker
            open
            onlyAllowSingleSelection
            initialSection="NetworkFiles"
            onClose={() => setPickerOpen(false)}
            validateSelection={(file) =>
              filestoreTargetOf(file)
                ? Result.Ok(null)
                : Result.Error([new Error(t("fields.link.editor.onlyFilestoreItems"))])
            }
            onSubmit={(files) => {
              const picked = files
                .toArray()
                .map(filestoreTargetOf)
                .find((p) => p !== null);
              if (picked) onPick(picked.target, picked.filestoreName);
              setPickerOpen(false);
            }}
          />
        </Suspense>
      )}
    </>
  );
}

/**
 * The shared link-editor UI used by the extra-field editor (UpdateField) and the template-field
 * editor (LinkFieldValue), in three groups: target (Global ID field, Browse buttons, selected chip),
 * relation type, then version, which a Filestore item target does not have. Plus the picker and
 * version dialogs.
 *
 * Controlled and presentational: it owns only its dialogs' open-state, the layout, and whether
 * filestores are switched on. Staged
 * values, validation and commit stay with each caller, which differ.
 */
export default function LinkEditor({
  relationType,
  onRelationTypeChange,
  relationOptions,
  relationFreeSolo,
  relationLabel,
  relationError,
  relationHelperText,
  targetHeading,
  nestHeadings = false,
  targetGlobalId,
  targetName,
  onTargetChange,
  targetError,
  targetHelperText,
  validationMessage,
  versionPin,
  onVersionPinChange,
  canPinVersion,
  filestoreTarget,
  filestoreName,
  onFilestoreTargetChange,
}: LinkEditorProps): React.ReactElement {
  const { t } = useTranslation("inventory");
  const [browserOpen, setBrowserOpen] = useState(false);
  const [elnOpen, setElnOpen] = useState(false);
  const [versionDialogOpen, setVersionDialogOpen] = useState(false);
  const targetIcon = targetGlobalId ? iconForGlobalId(targetGlobalId) : null;
  const groupHeadingSx = { fontWeight: 700, fontSize: "1rem" } as const;
  const filestoreLabel = filestoreTarget
    ? filestoreName
      ? t("fields.link.field.filestoreItemLabel", {
          filestore: filestoreName,
          path: filestoreTarget.remotePath,
        })
      : filestoreTarget.remotePath
    : "";

  // headings take their level from the ambient context: this component mounts at two depths
  const body = (
    <Box>
      <Heading variant="h6" sx={groupHeadingSx}>
        {targetHeading ?? t("fields.link.editor.target")}
      </Heading>
      <Stack
        direction="row"
        spacing={1}
        // useFlexGap so a wrapped line gets real vertical spacing; Stack's default
        // sibling-margin implementation of `spacing` leaves wrapped lines touching
        useFlexGap
        sx={{ mt: 0.5, flexWrap: "wrap", alignItems: "flex-start" }}
        data-test-id="LinkEditor-targetRow"
      >
        <TextField
          // no floating label: variant="standard" stacks one above the input, which drops the
          // input below the neighbouring Browse buttons. The group heading above names this
          // control, the helper text says what to put in it, and aria-label keeps it announced.
          placeholder={t("fields.link.editor.targetPlaceholder")}
          value={targetGlobalId}
          onChange={(e) => onTargetChange(e.target.value, "")}
          size="small"
          variant="standard"
          // a Global ID is short (about 20 characters at the very most, usually far fewer), so the
          // field is sized to its content rather than flexing to fill the row
          sx={{ width: "11em", flexShrink: 0 }}
          helperText={targetHelperText}
          error={targetError}
          slotProps={{ htmlInput: { "aria-label": t("fields.link.editor.targetGlobalId") } }}
        />
        <Button
          size="small"
          variant="outlined"
          aria-label={t("fields.link.editor.browseInventory")}
          onClick={() => setBrowserOpen(true)}
        >
          {t("fields.link.editor.browseInventory")}
        </Button>
        <Button
          size="small"
          variant="outlined"
          aria-label={t("fields.link.editor.browseEln")}
          onClick={() => setElnOpen(true)}
        >
          {t("fields.link.editor.browseEln")}
        </Button>
        {onFilestoreTargetChange && <BrowseFilestores onPick={onFilestoreTargetChange} />}
      </Stack>
      {/* Below the row, not in it: in the row the chip shrank, and a shrunk chip clips its own
          delete icon. */}
      {filestoreTarget ? (
        <Box sx={{ mt: 1 }}>
          <Chip
            size="small"
            sx={{ [`&.${chipClasses.deletable}`]: { pl: 0.5 } }}
            icon={<FilestoreIcon />}
            label={filestoreLabel}
            aria-label={t("fields.link.field.filestoreTarget", { target: filestoreLabel })}
            onDelete={() => onFilestoreTargetChange?.(null, "")}
          />
        </Box>
      ) : targetGlobalId ? (
        <Box sx={{ mt: 1 }}>
          <Chip
            // the accented theme zeroes padding on deletable chips; restore the non-edit
            // pill's 4px so the type icon is not flush against the edge
            size="small"
            sx={{ [`&.${chipClasses.deletable}`]: { pl: 0.5 } }}
            icon={targetIcon ? <RecordTypeIcon record={targetIcon} aria-hidden /> : undefined}
            label={targetName ? `${targetGlobalId} — ${targetName}` : targetGlobalId}
            onDelete={() => onTargetChange("", "")}
            data-test-id="LinkTarget-globalId"
          />
        </Box>
      ) : null}
      {validationMessage ? <FormHelperText error>{validationMessage}</FormHelperText> : null}
      <Box sx={{ mt: 2 }}>
        <Autocomplete
          freeSolo={relationFreeSolo}
          options={relationOptions}
          value={relationFreeSolo ? relationType : relationType === "" ? null : relationType}
          onChange={relationFreeSolo ? undefined : (_event, value) => onRelationTypeChange(value ?? "")}
          onInputChange={relationFreeSolo ? (_event, value) => onRelationTypeChange(value) : undefined}
          renderInput={(params) => {
            const { slotProps, ...textFieldProps } = params;
            return (
              <TextField
                {...textFieldProps}
                variant="standard"
                label={relationLabel}
                error={relationError}
                helperText={relationHelperText}
                slotProps={{
                  ...slotProps,
                  htmlInput: {
                    ...slotProps.htmlInput,
                    "aria-label": relationLabel,
                  },
                }}
              />
            );
          }}
        />
      </Box>
      {!filestoreTarget && (
        <>
          <Heading variant="h6" sx={{ mt: 2, ...groupHeadingSx }}>
            {t("fields.link.editor.version")}
          </Heading>
          <Stack
            direction="row"
            spacing={1}
            sx={{ mt: 0.5, alignItems: "center" }}
            data-test-id="LinkEditor-versionRow"
          >
            <Chip
              size="small"
              variant="outlined"
              label={
                versionPin != null
                  ? t("fields.link.editor.pinnedVersion", { version: versionPin })
                  : t("fields.link.editor.latest")
              }
              data-test-id="LinkEditor-version"
            />
            <IconButton
              size="small"
              aria-label={
                targetGlobalId
                  ? t("fields.link.editor.pinVersionFor", { globalId: targetGlobalId })
                  : t("fields.link.editor.pinVersion")
              }
              disabled={!canPinVersion}
              onClick={() => setVersionDialogOpen(true)}
            >
              <HistoryIcon fontSize="small" />
            </IconButton>
          </Stack>
        </>
      )}

      <LinkTargetBrowser
        open={browserOpen}
        onCancel={() => setBrowserOpen(false)}
        onPick={(target) => {
          onTargetChange(target.globalId, target.name);
          setBrowserOpen(false);
        }}
      />
      <ElnRecordPicker
        open={elnOpen}
        onCancel={() => setElnOpen(false)}
        onPick={(target) => {
          onTargetChange(target.globalId, target.name);
          setElnOpen(false);
        }}
      />
      <VersionLockDialog
        open={versionDialogOpen}
        globalId={targetGlobalId}
        currentVersionPin={versionPin}
        onConfirm={(pin) => {
          setVersionDialogOpen(false);
          onVersionPinChange(pin);
        }}
        onCancel={() => setVersionDialogOpen(false)}
      />
    </Box>
  );
  return nestHeadings ? <HeadingContext>{body}</HeadingContext> : body;
}
