import Alert from "@mui/material/Alert";
import Button from "@mui/material/Button";
import DialogActions from "@mui/material/DialogActions";
import DialogContent from "@mui/material/DialogContent";
import DialogTitle from "@mui/material/DialogTitle";
import List from "@mui/material/List";
import ListItem from "@mui/material/ListItem";
import Step from "@mui/material/Step";
import StepContent from "@mui/material/StepContent";
import StepLabel from "@mui/material/StepLabel";
import Stepper from "@mui/material/Stepper";
import Decimal from "decimal.js";
import { omit } from "es-toolkit";
import { observer } from "mobx-react-lite";
import React from "react";
import { useTranslation } from "react-i18next";
import SubmitSpinnerButton from "@/components/SubmitSpinnerButton";
import useUiPreference from "@/hooks/api/useUiPreference";
import useViewportDimensions from "@/hooks/browser/useViewportDimensions";
import { mkAlert } from "@/stores/contexts/Alert";
import { CELSIUS, categoryOfUnit } from "@/stores/definitions/Units";
import ContainerModel from "@/stores/models/ContainerModel";
import AlwaysNewFactory from "@/stores/models/Factory/AlwaysNewFactory";
import { getUnitId, getValue } from "@/stores/models/HasQuantity";
import type SubSampleModel from "@/stores/models/SubSampleModel";
import type TemplateModel from "@/stores/models/TemplateModel";
import getRootStore from "@/stores/stores/getRootStore";
import type { UnitCategory } from "@/stores/stores/UnitStore";
import { showToastWhilstPending } from "@/util/alerts";
import { amountIsStorable } from "@/util/decimals";
import { getErrorMessage } from "@/util/error";
import ContextDialog from "../ContextMenu/ContextDialog";
import useLinkTargetSummary from "../Fields/Link/useLinkTargetSummary";
import { buildFacadeRequest } from "./buildOperationRequest";
import type { DocumentationSelection } from "./DocumentationStep";
import DocumentationStep from "./DocumentationStep";
import OperationConfirmation from "./OperationConfirmation";
import OperationDetailsStep from "./OperationDetailsStep";
import OperationPicker from "./OperationPicker";
import {
  amountKeysFor,
  type InventoryOperation,
  operations,
  resolveDefaultAmountMode,
  resolveProcessName,
  usesAmountModes,
} from "./operations";
import {
  fetchContainer,
  type OperationResult,
  PlacementRefused,
  performOperation,
  placeSubSamples,
  sampleNameAvailable,
  useDescribeOperationError,
} from "./operationsApi";
import {
  amountTakenExceedsOrigin,
  amountTooLarge,
  commonAmount,
  detailsValid,
  originBlockedReason,
  quantityExceedsOrigin,
  reconcileRestoredQuantities,
} from "./operationValidation";
import PlacementStep from "./PlacementStep";
import {
  buildPlacementRecords,
  originContainerId,
  type PlacementSelection,
  placementBlocker,
  prepareContainer,
  releaseContainer,
  usableContainer,
  WORKBENCH,
} from "./placement";
import { addProcessName, processNameDefaultAfterPerform, rememberKey } from "./processNames";
import {
  fetchLatestOperationPreferences,
  normalizeOperationPreferences,
  normalizeProcessValues,
  OPERATION_PREFERENCES,
  type OperationPreferences,
  type ProcessValues,
  type RememberedPlacement,
} from "./processValues";
import { derivedSampleName, firstAvailableName } from "./sampleNaming";
import TemplateStep, { type TemplateSelection } from "./TemplateStep";
import {
  initialTemplateSelection,
  resolveTemplateId,
  templateBlockReason,
  templateSelectionFor,
  templateSelectionToDefault,
  templateStepValid,
} from "./templateResolution";
import type { AmountMode, OperationInputs, OperationOrigin, OperationQuantity, PerSubsampleAmounts } from "./types";
import { resolveLabelFrom, UNSET_UNIT } from "./types";

const DEDUP_DEBOUNCE_MS = 300;

function buildInitialValues(operation: InventoryOperation, origin: SubSampleModel): OperationInputs {
  const unitId = getUnitId(origin.quantity);
  const values: OperationInputs = {};
  for (const input of operation.inputs) {
    if (input.type === "text") {
      values[input.key] = typeof input.default === "string" ? input.default : "";
    } else if (input.type === "integer") {
      values[input.key] = typeof input.default === "number" ? input.default : (input.min ?? 1);
    } else if (input.type === "quantity") {
      values[input.key] = { numericValue: 0, unitId };
    } else {
      values[input.key] = {
        numericValue: typeof input.default === "number" ? input.default : -80,
        unitId: CELSIUS,
      };
    }
  }
  return values;
}

const stepLabelKeys = {
  details: "operations.wizard.step.details",
  template: "operations.wizard.step.template",
  amounts: "operations.wizard.step.amounts",
  documentation: "operations.wizard.step.documentation",
  placement: "operations.wizard.step.placement",
} as const;

function freshValues(operation: InventoryOperation, origin: SubSampleModel, current: OperationInputs): OperationInputs {
  const values = buildInitialValues(operation, origin);
  const unitId = getUnitId(origin.quantity);
  if (operation.effect.countFrom) values[operation.effect.countFrom] = 1;
  if (operation.effect.eachAmountFrom) values[operation.effect.eachAmountFrom] = { numericValue: 1, unitId };
  if (operation.effect.amountTakenFrom) values[operation.effect.amountTakenFrom] = { numericValue: 1, unitId };
  const nameFrom = operation.effect.nameFrom;
  if (nameFrom) values[nameFrom] = current[nameFrom] ?? "";
  const pnFrom = operation.effect.processNameFrom;
  if (pnFrom) values[pnFrom] = current[pnFrom] ?? "";
  return values;
}

function toOrigin(origin: SubSampleModel): OperationOrigin {
  return {
    id: Number(origin.id),
    globalId: origin.globalId ?? "",
    name: origin.name ?? "",
    quantity: origin.quantity ? { numericValue: getValue(origin.quantity), unitId: getUnitId(origin.quantity) } : null,
  };
}

/**
 * Molarity and concentration units are real, server-supported units a subsample can hold, but have
 * no common unit. 0 is the safe fallback: an unconvertible origin sorts as smallest, and
 * allSameCategory is already false for those units, so Pool stays disabled either way.
 */
function commonQuantity(origin: SubSampleModel): Decimal {
  const quantity = toOrigin(origin).quantity;
  return (quantity && commonAmount(quantity)) ?? new Decimal(0);
}

/**
 * Because a Pool takes the same shared amount from every origin, the smallest origin is the binding
 * constraint, so checking against it is equivalent to checking every origin.
 */
function representativeOrigin(origins: Array<SubSampleModel>): SubSampleModel {
  return origins.reduce((smallest, o) => (commonQuantity(o).lessThan(commonQuantity(smallest)) ? o : smallest));
}

function OperationWizard({
  open,
  onClose,
  origins,
  pendingRenewals,
  onPerformed,
  excludedOperationKeys,
}: {
  open: boolean;
  onClose: () => void;
  origins: Array<SubSampleModel>;
  /**
   * Where to publish the outstanding lock renewals, so a caller that releases the locks without
   * going through onClose (an unmount) can order its release behind them too.
   */
  pendingRenewals?: React.MutableRefObject<Promise<unknown>>;
  /** `null` when the operation creates no sample (Destroy). */
  onPerformed?: (sample: OperationResult | null) => void;
  /** Hides matching operations from the picker, e.g. a caller for whom Destroy makes no sense. */
  excludedOperationKeys?: ReadonlySet<string>;
}): React.ReactNode {
  const { t, i18n } = useTranslation(["inventory", "common"]);
  const resolveLabel = resolveLabelFrom(t);
  const describeOperationError = useDescribeOperationError();
  const availableOperations = excludedOperationKeys
    ? operations.filter((op) => !excludedOperationKeys.has(op.key))
    : operations;
  const origin = representativeOrigin(origins);
  // Derived via categoryOfUnit rather than SubSampleModel.quantityCategory: that getter throws when
  // the (localStorage-backed) unit store has no entry for the id, which is every id before GET
  // /units first resolves, crashing the wizard before it renders. categoryOfUnit needs no store and
  // returns null instead for an unset or unrecognised unit.
  const categoryOf = (subSample: SubSampleModel): UnitCategory | null => categoryOfUnit(getUnitId(subSample.quantity));
  const originCategory = categoryOf(origin);
  // An undeterminable category is not a match: it must leave Pool disabled rather than enable it
  // on two nulls comparing equal.
  const allSameCategory = originCategory !== null && origins.every((o) => categoryOf(o) === originCategory);
  const { isViewportSmall } = useViewportDimensions();
  const [operation, setOperation] = React.useState<InventoryOperation | null>(null);
  const [values, setValues] = React.useState<OperationInputs>({});
  const [documentation, setDocumentation] = React.useState<DocumentationSelection>(null);
  const [placement, setPlacement] = React.useState<PlacementSelection>(WORKBENCH);
  const placementContainer = placement.mode === "container" ? placement.container : null;
  React.useEffect(() => {
    if (!open || !placementContainer) return;
    return () => releaseContainer(placementContainer);
  }, [open, placementContainer]);
  // A remembered document may have been trashed since it was saved. The link is kept (the user
  // decides), but the user is told, on the summary as well because a complete bundle skips the step.
  const documentationTrashed = useLinkTargetSummary(documentation?.globalId ?? "")?.deleted === true;
  const [remember, setRemember] = React.useState(false);
  const [amountMode, setAmountMode] = React.useState<AmountMode>("same");
  const [perSubsampleAmounts, setPerSubsampleAmounts] = React.useState<PerSubsampleAmounts>({});
  // When a complete remembered bundle loads, step one offers Perform straight away; "reviewing" is set
  // once the user chooses to step through the wizard instead (DevDocs/adr/0011).
  const [reviewing, setReviewing] = React.useState(false);
  const [sampleNameEdited, setSampleNameEdited] = React.useState(false);
  const [activeStep, setActiveStep] = React.useState(0);
  const [submitting, setSubmitting] = React.useState(false);
  const [templateSelection, setTemplateSelection] = React.useState<TemplateSelection>({
    mode: "unselected",
    templateId: null,
    remember: false,
  });
  const [storedOperationPreferences, setOperationPreferences] = useUiPreference<OperationPreferences | null>(
    OPERATION_PREFERENCES,
    { defaultValue: null },
  );
  const {
    values: processValues,
    names: processNames,
    defaults: processNameDefaults,
  } = normalizeOperationPreferences(storedOperationPreferences);

  const createdCount = operation?.effect.countFrom ? Number(values[operation.effect.countFrom] ?? 1) : 0;
  React.useEffect(() => {
    if (open && placementContainer) prepareContainer(placementContainer, createdCount);
  }, [open, placementContainer, createdCount]);

  // A remembered container is stored by id, so it is fetched again: it may since have been trashed,
  // filled or unshared, in which case it stays unpicked and the user is told. Until the fetch
  // settles, the placement is an unpicked container, which holds back the fast path. With no
  // remembered run, the first origin's own container is offered instead when it can take the new
  // subsamples (D5); the workbench stands in while it loads, and silently if it cannot.
  const [pendingPlacement, setPendingPlacement] = React.useState<{
    containerId: number;
    remembered: RememberedPlacement | null;
  } | null>(null);
  const [placementNote, setPlacementNote] = React.useState<string | null>(null);
  // Set when a remembered run keeps a container: if Location turns out to be the only step left to
  // complete (a grid's locations are never remembered), the wizard opens there instead of on
  // Details. One decision per bundle; any navigation or edit before it is taken cancels it.
  const [landOnPlacement, setLandOnPlacement] = React.useState(false);
  // While on the step it landed on, the wizard offers "Review / edit" in place of Back, as the
  // fast path does.
  const [landed, setLanded] = React.useState(false);
  const placementCheckId = React.useRef(0);
  const createdCountRef = React.useRef(createdCount);
  createdCountRef.current = createdCount;

  /** `undefined` when there is no remembered run, `null` when the run remembered the workbench. */
  const applyRememberedPlacement = (remembered: RememberedPlacement | null | undefined, mayLand: boolean) => {
    placementCheckId.current++;
    setPlacementNote(null);
    setLandOnPlacement(mayLand && Boolean(remembered));
    setLanded(false);
    setPlacement(remembered ? { mode: "container", container: null } : WORKBENCH);
    const originId = remembered === undefined ? originContainerId(origins) : null;
    setPendingPlacement(
      remembered
        ? { containerId: remembered.containerId, remembered }
        : originId === null
          ? null
          : { containerId: originId, remembered: null },
    );
  };

  const onPlacementChange = (next: PlacementSelection) => {
    placementCheckId.current++;
    setLandOnPlacement(false);
    setPlacementNote(null);
    setPlacement(next);
  };

  // Not React Query: the result is a MobX model the step mutates in place, which a shared query
  // cache would hand to the next caller with that state still on it.
  React.useEffect(() => {
    if (!pendingPlacement) return;
    const checkId = ++placementCheckId.current;
    const { containerId, remembered } = pendingPlacement;
    void (async () => {
      let container: Awaited<ReturnType<typeof fetchContainer>> | null = null;
      try {
        container = usableContainer(await fetchContainer(containerId), createdCountRef.current);
      } catch (error) {
        console.warn(
          "Could not fetch the container to place the new subsamples in",
          getErrorMessage(error, "unknown error"),
        );
      }
      if (checkId !== placementCheckId.current) return;
      setPendingPlacement(null);
      if (container) {
        setPlacement({ mode: "container", container });
        return;
      }
      // A remembered choice that cannot be honoured stays an unpicked container, so the run lands on
      // the picker with the note; the origin's container (D5) was only a suggestion.
      if (remembered)
        setPlacementNote(t("operations.placement.rememberedUnavailable", { container: remembered.containerName }));
      else setPlacement(WORKBENCH);
    })();
  }, [pendingPlacement, t]);

  const stepKeys: ReadonlyArray<string> = operation
    ? (operation.steps ?? ["details", "template", "amounts", "documentation", "placement", "confirm"])
    : [];
  const isLast = activeStep === stepKeys.length - 1;

  const amountKeys: ReadonlySet<string> = operation ? amountKeysFor(operation) : new Set();
  const detailKeys: ReadonlySet<string> = operation
    ? new Set(operation.inputs.map((i) => i.key).filter((k) => !amountKeys.has(k)))
    : new Set();
  const amountCategory = templateSelection.quantityCategory ?? originCategory;
  // A multi-origin operation (Pool) has several parent samples, so "use parent template" is
  // ambiguous and never offered for it.
  const parentHasTemplateFor = (op: InventoryOperation | null) =>
    !op?.requiresMultiple && (origin.sample.templateId ?? null) !== null;
  const parentHasTemplate = parentHasTemplateFor(operation);

  const parentTemplateId = origin.sample.templateId ?? null;

  // This check lives HERE, not in TemplateStep, because the gate it feeds (templateStepValid) is
  // evaluated on every step including step one, while the wizard renders only the active step - a
  // check owned by the step would never run for the one-click fast path. The step only displays
  // this status.
  const [parentTemplateError, setParentTemplateError] = React.useState<string | null>(null);
  const [parentTemplateChecking, setParentTemplateChecking] = React.useState(false);
  const parentCheckIdRef = React.useRef(0);

  /**
   * Both template checks want the same three answers from one lookup: the template is gone or
   * unreadable, it is in the trash, or it has a mandatory field with no default. Only the trashed
   * wording and what the caller does with the result differ.
   */
  const checkTemplate = React.useCallback(
    async (
      id: number,
      deletedMessage: (name: string) => string,
    ): Promise<{ error: string } | { template: TemplateModel }> => {
      try {
        const template = await getRootStore().searchStore.getTemplate(id, null, new AlwaysNewFactory());
        // A trashed template is still readable (soft deletion), so the flag is the only signal.
        if (template.deleted) return { error: deletedMessage(template.name) };
        const reason = templateBlockReason(template, i18n.resolvedLanguage ?? i18n.language);
        if (reason.blocked)
          return {
            error: t("operations.template.mandatoryFieldsError", { count: reason.count, fields: reason.fields }),
          };
        return { template };
      } catch {
        return { error: t("operations.template.lookupFailed") };
      }
    },
    [t, i18n.resolvedLanguage, i18n.language],
  );

  const needsParentTemplateCheck =
    parentHasTemplate &&
    parentTemplateId !== null &&
    templateSelection.mode === "fromSample" &&
    templateSelection.templateId === null;

  React.useEffect(() => {
    if (!needsParentTemplateCheck || parentTemplateId === null) {
      parentCheckIdRef.current++;
      setParentTemplateError(null);
      setParentTemplateChecking(false);
      return;
    }
    const checkId = ++parentCheckIdRef.current;
    setParentTemplateError(null);
    setParentTemplateChecking(true);
    void (async () => {
      const result = await checkTemplate(parentTemplateId, (name) =>
        t("operations.template.templateDeleted", { name }),
      );
      if (checkId !== parentCheckIdRef.current) return;
      if ("error" in result) setParentTemplateError(result.error);
      else
        setTemplateSelection((previous) =>
          previous.mode === "fromSample"
            ? { ...previous, templateId: parentTemplateId, quantityCategory: result.template.quantityCategory }
            : previous,
        );
      setParentTemplateChecking(false);
    })();
  }, [needsParentTemplateCheck, parentTemplateId, checkTemplate, t]);

  // A remembered template's id and name come from the stored bundle, not a check, so by now it may
  // have been renamed or moved to trash. One lookup settles both: the name is refreshed from the
  // server, and a template that is gone, trashed, or no longer usable drops the selection so the
  // user must choose another.
  const [rememberedTemplateError, setRememberedTemplateError] = React.useState<string | null>(null);
  const rememberedCheckIdRef = React.useRef(0);
  const rememberedTemplateId = templateSelection.mode === "remembered" ? templateSelection.templateId : null;
  const needsRememberedTemplateCheck = rememberedTemplateId !== null && templateSelection.pendingCheck === true;

  React.useEffect(() => {
    if (!needsRememberedTemplateCheck || rememberedTemplateId === null) {
      // Deliberately does NOT clear the error message here: rejecting a remembered template resets
      // the mode, which lands in this branch on the very next render and would wipe the explanation
      // the user still needs to see. It's cleared instead when the user makes their own choice, or
      // switches operation.
      rememberedCheckIdRef.current++;
      return;
    }
    const checkId = ++rememberedCheckIdRef.current;
    setRememberedTemplateError(null);
    void (async () => {
      // Always resets to "unselected", never initialTemplateSelection: the parent sample usually has
      // a template, so that fallback would resolve to "fromSample" and hand back one-click Perform
      // against a template the user never chose. The step must stay incomplete until they make an
      // explicit choice.
      const reject = (message: string) => {
        setRememberedTemplateError(message);
        setTemplateSelection((previous) =>
          previous.mode === "remembered" && previous.templateId === rememberedTemplateId
            ? { mode: "unselected", templateId: null, remember: previous.remember }
            : previous,
        );
      };
      const result = await checkTemplate(rememberedTemplateId, (name) =>
        t("operations.template.rememberedDeleted", { name }),
      );
      if (checkId !== rememberedCheckIdRef.current) return;
      if ("error" in result) {
        reject(result.error);
        return;
      }
      setTemplateSelection((previous) =>
        previous.mode === "remembered" && previous.templateId === rememberedTemplateId
          ? {
              ...previous,
              pendingCheck: false,
              templateName: result.template.name,
              quantityCategory: result.template.quantityCategory,
            }
          : previous,
      );
    })();
  }, [needsRememberedTemplateCheck, rememberedTemplateId, parentHasTemplate, checkTemplate, t]);

  const sampleNameBase = (op: InventoryOperation): string =>
    op.requiresMultiple ? resolveLabel(op.labelKey) : origin.sample.name;

  /**
   * A restored template selection, with "use parent template" dropped when this run has no parent
   * template to use (reachable when a bundle is reused on a different origin, or on a Pool where
   * "the parent" is ambiguous). Left as "fromSample", the step would demand a validated template id
   * that nothing could ever supply, leaving Next permanently disabled with no way for the user to
   * fix it.
   */
  const restoredTemplateSelection = (op: InventoryOperation, remembered: TemplateSelection): TemplateSelection =>
    remembered.mode === "fromSample" && !parentHasTemplateFor(op)
      ? { ...initialTemplateSelection(false), remember: remembered.remember }
      : remembered;

  const reconcileForOrigins = (
    op: InventoryOperation,
    restoredTemplate: TemplateSelection,
    vals: OperationInputs,
    perOrigin: PerSubsampleAmounts,
  ) =>
    reconcileRestoredQuantities({
      values: vals,
      perSubsampleAmounts: perOrigin,
      amountTakenFrom: op.effect.amountTakenFrom,
      eachAmountFrom: op.effect.eachAmountFrom,
      originUnitId: getUnitId(origin.quantity),
      createdCategory: restoredTemplate.quantityCategory ?? originCategory,
      perOriginUnitIds: Object.fromEntries(origins.map((o) => [o.globalId ?? "", getUnitId(o.quantity)])),
    });

  const stateForKey = (op: InventoryOperation, vals: OperationInputs) => {
    const key = rememberKey(op, vals);
    const bundle = normalizeProcessValues(processValues[key]);
    const base = freshValues(op, origin, vals);
    if (bundle) {
      const restoredTemplate = restoredTemplateSelection(op, templateSelectionFor(bundle.template));
      const reconciled = reconcileForOrigins(
        op,
        restoredTemplate,
        {
          ...base,
          ...bundle.values,
        },
        bundle.perSubsampleAmounts ?? {},
      );
      return {
        values: reconciled.values,
        templateSelection: restoredTemplate,
        documentation: bundle.documentation,
        amountMode: bundle.amountMode ?? resolveDefaultAmountMode(op),
        perSubsampleAmounts: reconciled.perSubsampleAmounts,
        placement: bundle.placement ?? null,
        remember: true,
      };
    }
    return {
      values: base,
      templateSelection: initialTemplateSelection(parentHasTemplateFor(op)),
      documentation: null,
      amountMode: resolveDefaultAmountMode(op),
      perSubsampleAmounts: {},
      placement: undefined,
      remember: false,
    };
  };

  const selectOperation = (op: InventoryOperation) => {
    const initial = buildInitialValues(op, origin);
    const savedProcessName = (op.effect.processNameFrom ? (processNameDefaults?.[op.key] ?? "") : "").trim();
    if (op.effect.processNameFrom && savedProcessName) initial[op.effect.processNameFrom] = savedProcessName;
    const s = stateForKey(op, initial);
    if (op.effect.nameFrom)
      s.values[op.effect.nameFrom] = derivedSampleName(sampleNameBase(op), resolveProcessName(op, s.values));
    setOperation(op);
    setValues(s.values);
    setTemplateSelection(s.templateSelection);
    setDocumentation(s.documentation);
    applyRememberedPlacement(s.placement, true);
    setRemember(s.remember);
    setAmountMode(s.amountMode);
    setPerSubsampleAmounts(s.perSubsampleAmounts);
    setReviewing(false);
    setSampleNameEdited(false);
    setRememberedTemplateError(null);
    setActiveStep(0);
  };

  const onDetailsChange = (next: OperationInputs, source?: { picked: boolean }) => {
    if (!operation) {
      setValues(next);
      return;
    }
    const pnFrom = operation.effect.processNameFrom;
    const nameFrom = operation.effect.nameFrom;
    if (pnFrom && next[pnFrom] !== values[pnFrom]) {
      const s = stateForKey(operation, next);
      let v = s.values;
      if (!sampleNameEdited && nameFrom)
        v = { ...v, [nameFrom]: derivedSampleName(sampleNameBase(operation), resolveProcessName(operation, v)) };
      setValues(v);
      setTemplateSelection(s.templateSelection);
      setDocumentation(s.documentation);
      applyRememberedPlacement(s.placement, Boolean(source?.picked));
      setRemember(s.remember);
      setAmountMode(s.amountMode);
      setPerSubsampleAmounts(s.perSubsampleAmounts);
      // A bundle matching a prefix of the name being typed must not swap Details for the summary;
      // a remembered name picked from the list may.
      setReviewing(!source?.picked);
      return;
    }
    if (nameFrom && next[nameFrom] !== values[nameFrom]) setSampleNameEdited(true);
    setLandOnPlacement(false);
    setValues(next);
  };

  // The checkbox only decides whether Perform saves this run; it never touches what was entered.
  const onRememberChange = setRemember;

  // A template picked in a DIFFERENT measurement category resets the created amount's prefilled
  // unit, so a stale unit from the old category can't survive into the request. The amount taken
  // FROM the origin stays in the origin's own category, so its unit is untouched.
  const onTemplateSelectionChange = (next: React.SetStateAction<TemplateSelection>) => {
    setRememberedTemplateError(null);
    const eachAmountFrom = operation?.effect.eachAmountFrom;
    const resolved = typeof next === "function" ? next(templateSelection) : next;
    const previousCategory = templateSelection.quantityCategory ?? originCategory;
    const nextCategory = resolved.quantityCategory ?? originCategory;
    if (eachAmountFrom && nextCategory !== previousCategory) {
      setValues((v) => {
        const each = v[eachAmountFrom] as OperationQuantity | undefined;
        return { ...v, [eachAmountFrom]: { numericValue: each?.numericValue ?? 1, unitId: UNSET_UNIT } };
      });
    }
    setTemplateSelection((previous) => (typeof next === "function" ? next(previous) : next));
  };

  // Keyed on the derived base name (not `values` itself) so this re-runs only when the process name
  // changes, not when it sets the sample name. Skipped once the user hand-edits the name.
  const sampleBaseName =
    operation?.effect.nameFrom && !sampleNameEdited
      ? derivedSampleName(sampleNameBase(operation), resolveProcessName(operation, values))
      : "";
  React.useEffect(() => {
    const nameFrom = operation?.effect.nameFrom;
    if (!operation || !nameFrom || sampleNameEdited || sampleBaseName === "") return;
    let cancelled = false;
    const timer = setTimeout(() => {
      void firstAvailableName(sampleBaseName, sampleNameAvailable).then((name) => {
        if (!cancelled) setValues((v) => ({ ...v, [nameFrom]: name }));
      });
    }, DEDUP_DEBOUNCE_MS);
    return () => {
      cancelled = true;
      clearTimeout(timer);
    };
  }, [operation, sampleBaseName, sampleNameEdited]);

  /*
   * Renewal is a POST that recreates a five-minute lock, so it is ordered against the release the
   * caller performs on close: closing while one is in flight lets the DELETE go first, and the late
   * POST then re-locks an origin whose wizard is already gone, with nothing left to release it.
   * The latest renewal is kept here and closeAfterRenewals waits for it (RSDEV-1231).
   */
  const ownRenewals = React.useRef<Promise<unknown>>(Promise.resolve());
  const renewals = pendingRenewals ?? ownRenewals;

  // Set the moment a close begins. Close waits for the renewals outstanding at that instant, so a
  // batch started afterwards would not be waited for and could land behind the caller's release.
  // A closing wizard has no lock left to keep alive, so it simply stops renewing.
  const closing = React.useRef(false);

  // A lock lasts five minutes and renewing a large Pool is one POST per origin, so steps renew at
  // most once a minute. The launcher has just taken the locks when the wizard opens.
  const lastRenewal = React.useRef(Date.now());
  React.useEffect(() => {
    if (open) lastRenewal.current = Date.now();
  }, [open]);

  const extendOriginLocks = () => {
    if (closing.current || Date.now() - lastRenewal.current < 60_000) return;
    lastRenewal.current = Date.now();
    const batch = Promise.allSettled(
      origins.map((o) =>
        o.acquireEditLock().catch((error: unknown) => {
          console.warn("Could not extend the edit lock on an operation origin", error);
        }),
      ),
    );
    // Folded in, not replaced: stepping again while a batch is still in flight would otherwise drop
    // the older one, and it could then land after the release. Batches are not chained to each
    // other, so a slow renewal never delays a later one; only close waits for them all.
    renewals.current = Promise.allSettled([renewals.current, batch]);
  };

  const closeAfterRenewals = () => {
    if (closing.current) return;
    closing.current = true;
    void renewals.current.then(onClose);
  };

  const locksLapsed = (): boolean =>
    origins.some((o) => o.lockExpired || (Boolean(o.lockExpiry) && Date.now() >= o.lockExpiry.getTime()));

  // Shown inside the dialog as well as in the toast: the toast sits outside the modal, where
  // assistive technology cannot reach it while the wizard is open.
  const [performError, setPerformError] = React.useState<Array<string> | null>(null);
  React.useEffect(() => {
    setPerformError(null);
  }, [activeStep, operation, reviewing]);

  const next = () => {
    extendOriginLocks();
    setLandOnPlacement(false);
    setLanded(false);
    setActiveStep((s) => s + 1);
  };

  const back = () => {
    extendOriginLocks();
    setLandOnPlacement(false);
    if (activeStep === 0) {
      setOperation(null);
      return;
    }
    setActiveStep((s) => s - 1);
  };

  // "all" is always valid: every origin is fully emptied, so over-removal cannot occur.
  const amountsStepValid = (): boolean => {
    if (!operation) return false;
    const sharedValid =
      detailsValid(operation, values, amountKeys) &&
      !amountTakenExceedsOrigin(operation, values, toOrigin(origin).quantity);
    if (!usesAmountModes(operation)) return sharedValid;
    const createdKeys: ReadonlySet<string> = new Set(
      [operation.effect.countFrom, operation.effect.eachAmountFrom].filter((k): k is string => Boolean(k)),
    );
    if (!detailsValid(operation, values, createdKeys)) return false;
    if (amountMode === "all") return true;
    if (amountMode === "perSubsample") {
      return origins.every((o) => {
        const q = perSubsampleAmounts[o.globalId ?? ""];
        if (!q || !Number.isFinite(q.numericValue) || q.unitId <= 0 || q.numericValue <= 0) return false;
        if (!amountIsStorable(q.numericValue) || amountTooLarge(q.numericValue)) return false;
        return !quantityExceedsOrigin(q, toOrigin(o).quantity);
      });
    }
    return sharedValid;
  };

  const stepValidFor = (key: string): boolean => {
    if (!operation) return false;
    // An operation that empties its origin (Destroy) skips the details step, where other operations
    // gate this, so enforce it for every step here instead.
    if (operation.effect.emptiesOrigin && origins.some((o) => commonQuantity(o).lessThanOrEqualTo(0))) return false;
    // Checked on EVERY origin explicitly, not just the representative: the two are equivalent today
    // (representative is the smallest), but the backend rule is per-origin, so the gate matches it.
    if (key === "details")
      return detailsValid(operation, values, detailKeys) && origins.every((o) => commonQuantity(o).greaterThan(0));
    if (key === "template") return templateStepValid(templateSelection);
    if (key === "amounts") return amountsStepValid();
    if (key === "placement")
      return (
        placement.mode === "workbench" ||
        (placement.container !== null && placementBlocker(placement.container, createdCount) === null)
      );
    return true;
  };

  const stepValid = (): boolean => stepValidFor(stepKeys[activeStep]);
  const allStepsValid = (): boolean => operation !== null && stepKeys.every(stepValidFor);
  const fastPath = operation !== null && activeStep === 0 && remember && !reviewing && allStepsValid();

  const placementIndex = stepKeys.indexOf("placement");
  const placementSettled =
    pendingPlacement === null && templateSelection.pendingCheck !== true && !parentTemplateChecking;
  const placementValid = stepValidFor("placement");
  const otherStepsValid = stepKeys.every((k) => k === "placement" || stepValidFor(k));
  React.useEffect(() => {
    if (!landOnPlacement || !placementSettled) return;
    setLandOnPlacement(false);
    if (placementIndex < 0 || placementValid || !otherStepsValid) return;
    setActiveStep(placementIndex);
    setLanded(true);
    // Reviewing, so returning to Details never flips the view to the one-click summary.
    setReviewing(true);
  }, [landOnPlacement, placementSettled, placementValid, otherStepsValid, placementIndex]);

  const closeUnlessSubmitting = () => {
    if (!submitting) closeAfterRenewals();
  };

  const submit = async (): Promise<void> => {
    if (!operation) return;
    if (locksLapsed()) {
      getRootStore().uiStore.addAlert(
        mkAlert({
          title: t("operations.wizard.originsLocked"),
          message: t("operations.wizard.lockExpired"),
          variant: "error",
        }),
      );
      return;
    }
    setSubmitting(true);
    setPerformError(null);
    extendOriginLocks();
    let created: OperationResult | null;
    try {
      // "fromSample" reads the origin sample's own template, so the parent must be loaded first.
      if (templateSelection.mode === "fromSample") await origin.sample.fetchAdditionalInfo();
      const templateId = operation.noOutput
        ? null
        : resolveTemplateId({
            mode: templateSelection.mode,
            pickedTemplateId: templateSelection.templateId,
            originSampleTemplateId: origin.sample.templateId ?? null,
          });
      const request = buildFacadeRequest({
        operation,
        values,
        origins: origins.map(toOrigin),
        templateId,
        documentedByGlobalId: documentation?.globalId ?? null,
        amountMode,
        perSubsampleAmounts,
      });
      created = await showToastWhilstPending(t("operations.wizard.inProgress"), performOperation(operation, request));
    } catch (error) {
      // The error's `message` for a rejected request is just "Errors detected: 1"; the actual reason
      // lives in the field-scoped errors array, which describeOperationError reads instead.
      const reasons = describeOperationError(error, operation);
      setPerformError(reasons);
      getRootStore().uiStore.addAlert(
        mkAlert({ title: t("operations.wizard.failed"), message: reasons.join("\n"), variant: "error" }),
      );
      // Re-read the origins: the usual rejection is "you asked for more than it holds", and the
      // amounts step validates against origin.quantity, so without a refresh the user could only
      // fail the same way again.
      try {
        await Promise.all(origins.map((o) => o.fetchAdditionalInfo()));
      } catch (refreshError) {
        console.warn("Could not refresh the origins after a rejected operation", refreshError);
      }
      setSubmitting(false);
      return;
    }
    // From here the operation has committed (output created, origins decremented), so nothing below
    // may report it as failed or leave the wizard open for a retry that would charge the origins
    // again. Bookkeeping errors are warnings, and the wizard closes.
    let placedIn: ContainerModel | null = null;
    if (created && placement.mode === "container" && placement.container) {
      const { container } = placement;
      const failed = t("operations.placement.failedAfterCreate", { container: container.name });
      try {
        await placeSubSamples(buildPlacementRecords(created.subSamples ?? [], container));
        placedIn = container;
      } catch (error) {
        getRootStore().uiStore.addAlert(
          mkAlert({
            title: failed,
            message:
              error instanceof PlacementRefused && error.reasons.length > 0
                ? error.reasons.join("\n")
                : getErrorMessage(error, failed),
            variant: "warning",
          }),
        );
      }
    }
    try {
      onPerformed?.(created);
    } catch (error) {
      console.error("onPerformed failed after the operation committed", error);
    }
    try {
      if (remember) {
        const key = rememberKey(operation, values);
        const bundle: ProcessValues = {
          values: omit(
            values,
            [operation.effect.nameFrom, operation.effect.processNameFrom].filter((k): k is string => Boolean(k)),
          ),
          template: templateSelectionToDefault(templateSelection),
          documentation,
          placement:
            placement.mode === "container" && placement.container
              ? { containerId: Number(placement.container.id), containerName: placement.container.name }
              : null,
          ...(usesAmountModes(operation)
            ? { amountMode, perSubsampleAmounts: amountMode === "perSubsample" ? perSubsampleAmounts : {} }
            : {}),
        };
        // One save of all three, applied to what the server holds now rather than this page's copy.
        const latest = await fetchLatestOperationPreferences().catch((error: unknown) => {
          console.warn("Could not read the latest remembered values; saving over this page's copy", error);
          return normalizeOperationPreferences(storedOperationPreferences);
        });
        const name = operation.effect.processNameFrom ? String(values[operation.effect.processNameFrom] ?? "") : "";
        setOperationPreferences({
          values: { ...latest.values, [key]: bundle },
          names: operation.effect.processNameFrom
            ? { ...latest.names, [operation.key]: addProcessName(latest.names[operation.key] ?? [], name) }
            : latest.names,
          defaults: operation.effect.processNameFrom
            ? processNameDefaultAfterPerform(latest.defaults, operation.key, name)
            : latest.defaults,
        });
      }
      closing.current = true;
      await renewals.current;
      onClose();
      await Promise.all(origins.map((o) => o.fetchAdditionalInfo()));
      // Through the fetcher, as Split and Duplicate do: performSearch would navigate to
      // /inventory/search and, from a record page, drop the permalink and load the default listing.
      const { fetcher } = getRootStore().searchStore.search;
      if (!fetcher.permalink) void fetcher.performInitialSearch(null);
      // The placement went through its own model, so the copy on screen still shows the old contents.
      // Not while it is being edited, so as not to overwrite unsaved changes.
      const onScreen = getRootStore().searchStore.activeResult;
      if (
        placedIn &&
        onScreen instanceof ContainerModel &&
        onScreen.id === placedIn.id &&
        onScreen.state === "preview"
      ) {
        await onScreen.fetchAdditionalInfo();
        onScreen.refreshAssociatedSearch();
      }
    } catch (error) {
      getRootStore().uiStore.addAlert(
        mkAlert({
          title: t("operations.wizard.refreshFailed"),
          message: getErrorMessage(error, t("operations.wizard.refreshFailed")),
          variant: "warning",
        }),
      );
    } finally {
      setSubmitting(false);
    }
  };

  const stepLabel = (key: string): string =>
    t(stepLabelKeys[key as keyof typeof stepLabelKeys] ?? "operations.wizard.step.confirm");

  const stepContent = (key: string): React.ReactNode => {
    if (!operation) return null;
    if (key === "details") {
      return (
        <OperationDetailsStep
          operation={operation}
          origin={origin}
          values={values}
          onChange={onDetailsChange}
          section="details"
          origins={origins}
          processNameOptions={
            operation.effect.processNameFrom ? (processNames?.[operation.key] ?? []).filter((n) => n.trim() !== "") : []
          }
        />
      );
    }
    if (key === "template") {
      return (
        <TemplateStep
          value={templateSelection}
          onChange={onTemplateSelectionChange}
          originSampleName={origin.sample.name}
          parentHasTemplate={parentHasTemplate}
          multipleParents={operation.requiresMultiple}
          parentTemplateChecking={parentTemplateChecking}
          parentTemplateError={parentTemplateError}
          rememberedTemplateError={rememberedTemplateError}
        />
      );
    }
    if (key === "amounts") {
      return (
        <OperationDetailsStep
          operation={operation}
          origin={origin}
          values={values}
          onChange={onDetailsChange}
          section="amounts"
          unitCategories={amountCategory ? [amountCategory] : []}
          origins={origins}
          amountMode={amountMode}
          onAmountModeChange={setAmountMode}
          perSubsampleAmounts={perSubsampleAmounts}
          onPerSubsampleAmountsChange={setPerSubsampleAmounts}
        />
      );
    }
    if (key === "documentation") {
      return (
        <>
          {trashedDocumentationWarning()}
          <DocumentationStep value={documentation} onChange={setDocumentation} />
        </>
      );
    }
    if (key === "placement") {
      return (
        <>
          {placementNoteAlert()}
          <PlacementStep value={placement} onChange={onPlacementChange} count={createdCount} />
        </>
      );
    }
    return confirmationStep();
  };

  const trashedDocumentationWarning = (): React.ReactNode =>
    documentationTrashed && documentation ? (
      <Alert severity="warning" sx={{ mb: 1 }}>
        {t("operations.documentation.trashed", { name: documentation.name })}
      </Alert>
    ) : null;

  const placementNoteAlert = (): React.ReactNode =>
    placementNote ? (
      <Alert severity="info" sx={{ mb: 1 }}>
        {placementNote}
      </Alert>
    ) : null;

  const confirmationStep = (): React.ReactNode => {
    if (!operation) return null;
    return (
      <>
        {performError ? (
          <Alert severity="error" sx={{ mb: 1 }}>
            {performError.length === 1 ? (
              performError[0]
            ) : (
              <List dense disablePadding>
                {performError.map((reason) => (
                  <ListItem key={reason} disableGutters>
                    {reason}
                  </ListItem>
                ))}
              </List>
            )}
          </Alert>
        ) : null}
        {trashedDocumentationWarning()}
        {placementNoteAlert()}
        <OperationConfirmation
          operation={operation}
          values={values}
          documentation={documentation}
          templateSelection={templateSelection}
          originSampleName={origin.sample.name}
          originName={origin.name ?? ""}
          originBlocked={originBlockedReason(origin.quantity)}
          amountMode={amountMode}
          perSubsampleAmounts={perSubsampleAmounts}
          origins={origins.map((o) => ({ globalId: o.globalId ?? "", name: o.name ?? "" }))}
          remember={remember}
          // A terminal operation (Destroy) has nothing to remember (no template/amounts/documentation),
          // so passing no handler hides the checkbox.
          onRememberChange={operation.noOutput ? undefined : onRememberChange}
          placement={placement}
        />
      </>
    );
  };

  const headingProcessName = operation?.effect.processNameFrom ? resolveProcessName(operation, values) : "";
  const heading = operation
    ? headingProcessName
      ? t("operations.wizard.headingWithProcess", {
          operation: resolveLabel(operation.labelKey),
          process: headingProcessName,
        })
      : resolveLabel(operation.labelKey)
    : t("operations.wizard.title");

  return (
    <ContextDialog open={open} onClose={closeUnlessSubmitting} maxWidth="sm" fullWidth disableBackdropClick>
      <DialogTitle>{heading}</DialogTitle>
      <DialogContent dividers sx={{ minHeight: operation ? "60vh" : undefined }}>
        {operation ? (
          fastPath ? (
            confirmationStep()
          ) : (
            <>
              <Stepper
                activeStep={activeStep}
                orientation={isViewportSmall ? "vertical" : "horizontal"}
                alternativeLabel={!isViewportSmall}
                sx={{ mb: isViewportSmall ? 0 : 2 }}
              >
                {stepKeys.map((key, index) => (
                  <Step key={key}>
                    <StepLabel aria-current={index === activeStep ? "step" : undefined}>{stepLabel(key)}</StepLabel>
                    {isViewportSmall ? (
                      <StepContent>{index === activeStep ? stepContent(key) : null}</StepContent>
                    ) : null}
                  </Step>
                ))}
              </Stepper>
              {isViewportSmall ? null : stepContent(stepKeys[activeStep])}
            </>
          )
        ) : (
          <OperationPicker
            operations={availableOperations}
            onSelect={selectOperation}
            selectionCount={origins.length}
            allSameCategory={allSameCategory}
          />
        )}
      </DialogContent>
      <DialogActions>
        <Button onClick={closeUnlessSubmitting} disabled={submitting}>
          {t("common:actions.cancel")}
        </Button>
        {operation ? (
          fastPath ? (
            <>
              <Button
                onClick={() => {
                  setLandOnPlacement(false);
                  setReviewing(true);
                }}
                disabled={submitting}
              >
                {t("operations.wizard.reviewEdit")}
              </Button>
              <SubmitSpinnerButton
                onClick={() => void submit()}
                loading={submitting}
                disabled={submitting || locksLapsed()}
                label={t("operations.wizard.perform")}
              />
            </>
          ) : (
            <>
              {landed ? (
                <Button
                  onClick={() => {
                    extendOriginLocks();
                    setLanded(false);
                    setActiveStep(0);
                  }}
                  disabled={submitting}
                >
                  {t("operations.wizard.reviewEdit")}
                </Button>
              ) : (
                <Button onClick={back} disabled={submitting}>
                  {t("common:actions.back")}
                </Button>
              )}
              {isLast ? (
                <SubmitSpinnerButton
                  onClick={() => void submit()}
                  loading={submitting}
                  // Gate Perform on EVERY step, not just the confirm step's own guards (e.g.
                  // Destroy's empty-origin block). Un-ticking "remember" here resets the earlier
                  // steps' values without leaving this step, so checking only this one could submit
                  // a run an earlier step would have blocked.
                  disabled={submitting || !allStepsValid() || locksLapsed()}
                  label={t("operations.wizard.perform")}
                />
              ) : (
                <Button
                  variant="contained"
                  color="callToAction"
                  disableElevation
                  onClick={next}
                  disabled={!stepValid()}
                >
                  {t("common:actions.next")}
                </Button>
              )}
            </>
          )
        ) : null}
      </DialogActions>
    </ContextDialog>
  );
}

export default observer(OperationWizard);
