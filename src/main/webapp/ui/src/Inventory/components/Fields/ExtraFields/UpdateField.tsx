import Button from "@mui/material/Button";
import Grid from "@mui/material/Grid";
import MenuItem from "@mui/material/MenuItem";
import Select from "@mui/material/Select";
import TextField from "@mui/material/TextField";
import { pick } from "es-toolkit";
import type React from "react";
import { useEffect, useState } from "react";
import { useTranslation } from "react-i18next";
import FormField from "../../../../components/Inputs/FormField";
import type { ExtraField, ExtraFieldType, FilestoreLinkTarget } from "../../../../stores/definitions/ExtraField";
import type { InventoryRecord } from "../../../../stores/definitions/InventoryRecord";
import { match } from "../../../../util/Util";
import { DATACITE_RELATION_TYPES, isValidDataCiteRelationType } from "../Link/dataciteRelationTypes";
import { isInventoryGlobalId, supportsVersionPin } from "../Link/iconForGlobalId";
import LinkEditor from "../Link/LinkEditor";
import { isSameFilestoreTarget, validateTarget } from "../Link/linkTarget";
import useLinkTargetCheck from "../Link/useLinkTargetCheck";
import useLinkTargetSummary from "../Link/useLinkTargetSummary";

type UpdateFieldArgs = {
  extraField: ExtraField;
  index: number;
  record: InventoryRecord;
};

type LinkState = {
  relationType: string;
  targetGlobalId: string;
  targetName: string;
  versionPin: number | null;
  filestoreTarget: FilestoreLinkTarget | null;
  filestoreName: string;
};

function emptyLinkState(): LinkState {
  return {
    relationType: "",
    targetGlobalId: "",
    targetName: "",
    versionPin: null,
    filestoreTarget: null,
    filestoreName: "",
  };
}

function linkStateFromExtraField(extraField: ExtraField): LinkState {
  const link = extraField.link;
  return link
    ? {
        relationType: link.relationType,
        targetGlobalId: link.targetGlobalId,
        targetName: "",
        versionPin: link.versionPin ?? null,
        filestoreTarget: link.filestoreTarget ?? null,
        filestoreName: "",
      }
    : emptyLinkState();
}

export default function UpdateField({ extraField, index, record }: UpdateFieldArgs): React.ReactNode {
  const { t } = useTranslation(["inventory", "common"]);
  const [fieldState, setFieldState] = useState<{
    name: string;
    type: ExtraFieldType | "";
  }>({ name: "", type: "" });
  const [errorMessage, setErrorMessage] = useState<string | null>(null);
  const [linkState, setLinkState] = useState<LinkState>(emptyLinkState());
  // set when Apply finds the typed target does not resolve on the server
  const [targetExistenceError, setTargetExistenceError] = useState<string | null>(null);
  const { checking: checkingTarget, check: checkTarget, supersede: supersedeTargetCheck } = useLinkTargetCheck();

  useEffect(() => {
    if (extraField) {
      setFieldState({
        name: extraField.name,
        type: extraField.type,
      });
      setLinkState(linkStateFromExtraField(extraField));
    }
  }, [extraField]);

  // Mid-edit values (name, type, and the link payload) live only in this editor and are
  // committed on Apply, keeping the model's pre-edit state intact for Cancel. The
  // record-level Save is greyed while ANY field editor is open (ExtraFieldModel.isValid
  // rejects an editing field), so staged edits cannot be silently lost to a premature
  // Save (RSDEV-1201). Syncing staged values into the model as they were typed (a previous
  // approach) made canSubmit's "something changed" check compare equal values, greying out
  // Apply on a fully-filled new field.

  const sourceGlobalId = record.globalId ?? "";
  const isLink = fieldState.type === "Link";
  const relationValid = !isLink || isValidDataCiteRelationType(linkState.relationType);
  const targetValidity =
    !isLink || linkState.filestoreTarget
      ? { ok: true, reason: "" }
      : validateTarget(linkState.targetGlobalId, sourceGlobalId);
  const linkValid = relationValid && targetValidity.ok;
  // surface the relation error on the relation field once the user has begun entering the link
  const showRelationError =
    isLink &&
    !relationValid &&
    (linkState.relationType !== "" || linkState.targetGlobalId !== "" || linkState.filestoreTarget !== null);
  const showTargetError = isLink && !targetValidity.ok && (linkState.targetGlobalId !== "" || !extraField.initial);

  const initialLink = linkStateFromExtraField(extraField);
  const linkChanged =
    extraField.type === "Link" &&
    (linkState.relationType !== initialLink.relationType ||
      linkState.targetGlobalId !== initialLink.targetGlobalId ||
      linkState.versionPin !== initialLink.versionPin ||
      !isSameFilestoreTarget(linkState.filestoreTarget, initialLink.filestoreTarget));

  // Surface an invalid in-progress edit of an existing link (e.g. a removed
  // target) on the model, so the record-level Save is blocked with an error
  // instead of silently reverting to the stored link. New fields are covered
  // by the live model sync above plus the model's own link validation. Only
  // Link fields are touched: Number fields manage invalidInput themselves.
  const dirtyAndInvalid = !extraField.initial && isLink && linkChanged && !linkValid;
  useEffect(() => {
    if (extraField.type !== "Link") return;
    extraField.setInvalidInput(dirtyAndInvalid);
  }, [dirtyAndInvalid, extraField]);

  // A no-access committed target (an unshared ELN item) cannot be
  // version-pinned, so the clock stays greyed while editing it. Keyed on the
  // committed target, so it clears after a successful Apply commits a
  // different, readable target and is reimposed on the next edit after Cancel.
  // Inventory targets keep a limited-read view, so they are never "no access".
  const committedTarget = extraField.link?.targetGlobalId ?? "";
  const committedSummary = useLinkTargetSummary(committedTarget);
  const committedNoAccess = committedSummary?.readable === false && !isInventoryGlobalId(committedTarget);

  const canSubmit =
    !errorMessage &&
    !targetExistenceError &&
    !checkingTarget &&
    fieldState.name !== "" &&
    fieldState.type !== "" &&
    (fieldState.type !== "Link" || linkValid) &&
    (fieldState.name !== extraField.name || fieldState.type !== extraField.type || linkChanged);

  const handleNameChange = ({ target: { value } }: { target: { value: string } }) => {
    supersedeTargetCheck();
    setFieldState({
      ...fieldState,
      name: value,
    });
    setErrorMessage(
      match<void, string | null>([
        [() => value === "", t("fields.extraFields.validation.emptyName")],
        [() => value.length > 255, t("fields.extraFields.validation.nameTooLong")],
        [
          () => {
            const unchangedName = value === extraField.name;
            return extraField.owner.fieldNamesInUse.filter((n) => n === value).length > Number(unchangedName);
          },
          t("fields.extraFields.validation.duplicateName"),
        ],
        [() => true, null],
      ])(),
    );
  };

  const handleTypeChange = ({ target: { value } }: { target: { value: string } }) => {
    supersedeTargetCheck();
    setFieldState({
      ...fieldState,
      type: value as ExtraFieldType,
    });
    if (value === "Link" && !linkState.targetGlobalId && !linkState.filestoreTarget) {
      setLinkState(emptyLinkState());
    }
  };

  // a version pin belongs to a specific target, so retargeting reverts to Latest
  const versionPinFor = (targetGlobalId: string): number | null =>
    targetGlobalId === linkState.targetGlobalId ? linkState.versionPin : null;

  // single handler for picks, typed edits, and clearing; globalId/name are "" when cleared
  const handleTargetChange = (globalId: string, name: string) => {
    supersedeTargetCheck();
    setTargetExistenceError(null);
    setLinkState({
      ...linkState,
      targetGlobalId: globalId,
      targetName: name,
      versionPin: versionPinFor(globalId),
      filestoreTarget: null,
      filestoreName: "",
    });
  };

  const handleFilestoreTargetChange = (filestoreTarget: FilestoreLinkTarget | null, filestoreName: string) => {
    supersedeTargetCheck();
    setTargetExistenceError(null);
    setLinkState({
      ...linkState,
      targetGlobalId: "",
      targetName: "",
      versionPin: null,
      filestoreTarget,
      filestoreName,
    });
  };

  const update = async () => {
    if (fieldState.type === "Link") {
      // a structurally-valid Global ID must also resolve to a real, readable
      // record; check (re)targeted links against the server before committing.
      // A picked filestore item is not checked here: the server checks on save that the filestore is the user's own.
      if (!linkState.filestoreTarget && linkState.targetGlobalId !== initialLink.targetGlobalId) {
        const result = await checkTarget(linkState.targetGlobalId);
        if (result === "superseded") return;
        if (result === "missing") {
          setTargetExistenceError(t("fields.extraFields.link.targetNotFound", { globalId: linkState.targetGlobalId }));
          return;
        }
      }
      extraField.setInvalidInput(false);
      record.updateExtraField(extraField.name, {
        name: fieldState.name,
        type: fieldState.type,
        link: linkState.filestoreTarget
          ? {
              relationType: linkState.relationType,
              targetGlobalId: "",
              versionPin: null,
              filestoreTarget: linkState.filestoreTarget,
            }
          : {
              relationType: linkState.relationType,
              targetGlobalId: linkState.targetGlobalId,
              versionPin: linkState.versionPin,
            },
      });
    } else {
      record.updateExtraField(extraField.name, {
        name: fieldState.name,
        type: fieldState.type,
      });
    }
  };

  const discardChanges = () => {
    extraField.setInvalidInput(false);
    record.updateExtraField(extraField.name, pick(extraField, ["name", "type"]));
  };

  if (!extraField) return null;

  return (
    <Grid
      container
      spacing={1}
      role="group"
      aria-label={
        extraField.id === null
          ? t("fields.extraFields.groups.new")
          : t("fields.extraFields.groups.editing", { name: extraField.name })
      }
    >
      <Grid size={{ md: 7, xs: 12 }}>
        <FormField
          value={fieldState.name}
          label={t("fields.extraFields.fields.fieldName")}
          renderInput={(props) => <TextField {...props} variant="standard" onChange={handleNameChange} />}
          maxLength={255}
          error={Boolean(errorMessage)}
          helperText={errorMessage}
        />
      </Grid>
      <Grid size={{ md: 5, xs: 12 }}>
        <FormField
          value={fieldState.type}
          label={t("fields.extraFields.fields.fieldType")}
          disabled={Boolean(extraField.id)}
          renderInput={(props) => (
            <Select
              {...props}
              sx={{ mt: 3 }}
              variant="standard"
              onChange={handleTypeChange}
              SelectDisplayProps={
                {
                  "aria-label": t("fields.extraFields.fields.fieldType"),
                  "data-testid": "FieldTypeSelect",
                } as React.HTMLAttributes<HTMLDivElement>
              }
            >
              <MenuItem value="Text">{t("fields.extraFields.fieldTypes.text")}</MenuItem>
              <MenuItem value="Number">{t("fields.extraFields.fieldTypes.number")}</MenuItem>
              <MenuItem value="Link">{t("fields.extraFields.fieldTypes.link")}</MenuItem>
            </Select>
          )}
        />
      </Grid>

      {fieldState.type === "Link" && (
        <Grid size={12}>
          <LinkEditor
            relationType={linkState.relationType}
            onRelationTypeChange={(value) => {
              supersedeTargetCheck();
              setLinkState({ ...linkState, relationType: value });
            }}
            relationOptions={[...DATACITE_RELATION_TYPES]}
            relationFreeSolo
            relationLabel={t("fields.extraFields.fields.relationType")}
            relationError={showRelationError}
            relationHelperText={showRelationError ? t("fields.extraFields.link.relationHelper") : ""}
            targetGlobalId={linkState.targetGlobalId}
            targetName={linkState.targetName}
            onTargetChange={handleTargetChange}
            targetError={Boolean(targetExistenceError) || showTargetError}
            targetHelperText={
              targetExistenceError ??
              (showTargetError ? targetValidity.reason : t("fields.extraFields.link.targetHelper"))
            }
            versionPin={linkState.versionPin}
            onVersionPinChange={(versionPin) => {
              supersedeTargetCheck();
              setLinkState({ ...linkState, versionPin });
            }}
            canPinVersion={
              linkState.targetGlobalId !== "" &&
              targetValidity.ok &&
              supportsVersionPin(linkState.targetGlobalId) &&
              !committedNoAccess
            }
            filestoreTarget={linkState.filestoreTarget}
            filestoreName={linkState.filestoreName}
            onFilestoreTargetChange={handleFilestoreTargetChange}
          />
        </Grid>
      )}

      <Grid size={12}>
        <Button
          color="callToAction"
          disableElevation
          variant="contained"
          aria-label={t("fields.extraFields.updateField.updateLabel")}
          onClick={() => {
            void update();
          }}
          disabled={!canSubmit}
          data-test-id={"ApplyOrUpdateButton"}
        >
          {extraField.initial ? t("fields.extraFields.updateField.apply") : t("fields.extraFields.updateField.update")}
        </Button>
        <Button
          style={{ marginLeft: "10px" }}
          disableElevation
          variant="text"
          aria-label={t("fields.extraFields.updateField.cancelLabel")}
          onClick={() => {
            supersedeTargetCheck();
            if (extraField.initial) {
              record.removeExtraField(null, index);
            } else {
              discardChanges();
            }
          }}
          data-test-id={"DiscardOrCancelButton"}
        >
          {extraField.initial ? t("fields.extraFields.updateField.discard") : t("common:actions.cancel")}
        </Button>
      </Grid>
    </Grid>
  );
}
