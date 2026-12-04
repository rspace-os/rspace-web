import { produce } from "immer";
import i18n from "@/modules/common/i18n";
import type { InventoryQuantityQueryResult } from "@/modules/inventory/queries";
import { convertFromGrams, getQuantityUnitSymbol, isMassUnit } from "@/modules/inventory/utils";
import type { EditableMolecule } from "./types";

/**
 * An edit the user can correct. The message is translated and safe to show.
 */
export class StoichiometryValidationError extends Error {
  constructor(message: string) {
    super(message);
    this.name = "StoichiometryValidationError";
  }
}

function equivalentMustBePositiveError(): StoichiometryValidationError {
  return new StoichiometryValidationError(
    i18n.t("common:stoichiometry.table.validation.mustBeGreaterThanZero", {
      field: i18n.t("common:stoichiometry.table.columns.equivalent"),
    }),
  );
}

function limitingEquivalentMustBePositiveError(): StoichiometryValidationError {
  return new StoichiometryValidationError(
    i18n.t("common:stoichiometry.table.validation.limitingEquivalentMustBeGreaterThanZero", {
      field: i18n.t("common:stoichiometry.table.columns.equivalent"),
    }),
  );
}

function isPositiveNumber(value: number | null): value is number {
  return value !== null && Number.isFinite(value) && value > 0;
}

function findLimitingReagent(molecules: ReadonlyArray<EditableMolecule>): EditableMolecule | undefined {
  return molecules.find((m) => m.limitingReagent && m.role === "REACTANT");
}

export type InventoryUpdateSelectionDisabledReason =
  | "missingInventoryLink"
  | "linkedStockUnavailable"
  | "nonMassInventoryQuantity"
  | "missingActualMass"
  | "insufficientStock";

export type InventoryUpdateEligibility = {
  disabledReason: InventoryUpdateSelectionDisabledReason | null;
  helperText: string | null;
  showInsufficientStockWarning: boolean;
  stockDisplay: InventoryUpdateStockDisplay;
};

export type InventoryUpdateRemainingStatus = "default" | "positive" | "zero" | "negative";

export type InventoryUpdateStockMetric = {
  rawValue: number | null;
  displayValue: string;
  unitLabel: string | null;
};

export type InventoryUpdateStockDisplay = {
  inStock: InventoryUpdateStockMetric;
  willUse: InventoryUpdateStockMetric;
  remaining: InventoryUpdateStockMetric;
  remainingStatus: InventoryUpdateRemainingStatus;
  warningText: string | null;
};

function formatInventoryUpdateMetricValue(value: number | null): string {
  if (value === null || Number.isNaN(value)) {
    return "—";
  }

  // Do not round down to zero
  if (value > 0 && value < 0.0005) {
    return value.toLocaleString(undefined, {
      maximumSignificantDigits: 12,
    });
  }

  const normalizedValue = Math.abs(value) < 0.0005 ? 0 : value;

  return normalizedValue.toLocaleString(undefined, {
    minimumFractionDigits: 1,
    maximumFractionDigits: 3,
  });
}

function makeStockMetric(rawValue: number | null, unitLabel: string | null): InventoryUpdateStockMetric {
  return {
    rawValue,
    displayValue: formatInventoryUpdateMetricValue(rawValue),
    unitLabel,
  };
}

function makeEmptyStockDisplay(): InventoryUpdateStockDisplay {
  return {
    inStock: makeStockMetric(null, null),
    willUse: makeStockMetric(null, null),
    remaining: makeStockMetric(null, null),
    remainingStatus: "default",
    warningText: null,
  };
}

function buildInventoryUpdateStockDisplay(
  quantity: { numericValue: number; unitId: number },
  actualAmount: EditableMolecule["actualAmount"],
): InventoryUpdateStockDisplay {
  const unitLabel = getQuantityUnitSymbol(quantity.unitId);
  const inStock = makeStockMetric(quantity.numericValue, unitLabel);

  if (!isMassUnit(quantity.unitId)) {
    return {
      inStock,
      willUse: makeStockMetric(null, unitLabel),
      remaining: makeStockMetric(null, unitLabel),
      remainingStatus: "default",
      warningText: null,
    };
  }

  if (actualAmount === null || actualAmount === undefined) {
    return {
      inStock,
      willUse: makeStockMetric(null, unitLabel),
      remaining: makeStockMetric(null, unitLabel),
      remainingStatus: "default",
      warningText: null,
    };
  }

  const willUseValue = convertFromGrams(Number(actualAmount), quantity.unitId);
  if (willUseValue === null) {
    return {
      inStock,
      willUse: makeStockMetric(null, unitLabel),
      remaining: makeStockMetric(null, unitLabel),
      remainingStatus: "default",
      warningText: null,
    };
  }

  const rawRemainingValue = quantity.numericValue - willUseValue;
  const remainingValue =
    rawRemainingValue > 0 && rawRemainingValue < 0.0005
      ? rawRemainingValue
      : Math.abs(rawRemainingValue) < 0.0005
        ? 0
        : rawRemainingValue;
  const remainingStatus: InventoryUpdateRemainingStatus =
    remainingValue < 0 ? "negative" : remainingValue === 0 ? "zero" : "positive";

  return {
    inStock,
    willUse: makeStockMetric(willUseValue, unitLabel),
    remaining: makeStockMetric(remainingValue, unitLabel),
    remainingStatus,
    warningText: remainingStatus === "negative" ? i18n.t("common:stoichiometry.inventoryLink.insufficientStock") : null,
  };
}

function getInventoryUpdateDisabledReasonText(reason: InventoryUpdateSelectionDisabledReason): string {
  const keys = {
    missingInventoryLink: "common:stoichiometry.inventoryUpdate.linkRequired",
    linkedStockUnavailable: "common:stoichiometry.inventoryUpdate.linkedStockUnavailable",
    nonMassInventoryQuantity: "common:stoichiometry.inventoryUpdate.nonMassInventoryQuantity",
    missingActualMass: "common:stoichiometry.inventoryUpdate.missingActualMass",
    insufficientStock: "common:stoichiometry.inventoryLink.insufficientStock",
  } as const;
  return i18n.t(keys[reason]);
}

export function getInventoryUpdateEligibility(
  molecule: EditableMolecule,
  linkedInventoryQuantityInfoByGlobalId: ReadonlyMap<string, InventoryQuantityQueryResult> = new Map<
    string,
    InventoryQuantityQueryResult
  >(),
): InventoryUpdateEligibility {
  const inventoryItemGlobalId = molecule.inventoryLink?.inventoryItemGlobalId;
  if (!inventoryItemGlobalId) {
    return {
      disabledReason: "missingInventoryLink",
      helperText: getInventoryUpdateDisabledReasonText("missingInventoryLink"),
      showInsufficientStockWarning: false,
      stockDisplay: makeEmptyStockDisplay(),
    };
  }

  const linkedInventoryQuantityInfo = linkedInventoryQuantityInfoByGlobalId.get(inventoryItemGlobalId);
  if (linkedInventoryQuantityInfo?.status !== "available" || !linkedInventoryQuantityInfo.quantity) {
    return {
      disabledReason: "linkedStockUnavailable",
      helperText: getInventoryUpdateDisabledReasonText("linkedStockUnavailable"),
      showInsufficientStockWarning: false,
      stockDisplay: makeEmptyStockDisplay(),
    };
  }

  const { quantity } = linkedInventoryQuantityInfo;
  const stockDisplay = buildInventoryUpdateStockDisplay(quantity, molecule.actualAmount);
  const stockDeducted = molecule.inventoryLink?.stockDeducted === true;

  const showInsufficientStockWarning = !stockDeducted && stockDisplay.remainingStatus === "negative";

  let disabledReason: InventoryUpdateSelectionDisabledReason | null = null;
  if (!isMassUnit(quantity.unitId)) {
    disabledReason = "nonMassInventoryQuantity";
  } else if (molecule.actualAmount == null) {
    disabledReason = "missingActualMass";
  } else if (showInsufficientStockWarning) {
    disabledReason = "insufficientStock";
  }

  return {
    disabledReason,
    helperText: stockDeducted
      ? i18n.t("common:stoichiometry.inventoryUpdate.stockDeductedWarning")
      : disabledReason === null || disabledReason === "insufficientStock"
        ? null
        : getInventoryUpdateDisabledReasonText(disabledReason),
    showInsufficientStockWarning,
    stockDisplay,
  };
}

export function calculateMoles(
  mass: EditableMolecule["mass"],
  molecularWeight: EditableMolecule["molecularWeight"],
): EditableMolecule["moles"] {
  if (mass === null || molecularWeight === null || molecularWeight <= 0) {
    return null;
  }
  return mass / molecularWeight;
}

export function hasDuplicateInventoryLink(
  molecules: ReadonlyArray<EditableMolecule>,
  moleculeId: number,
  inventoryItemGlobalId: string,
): boolean {
  return molecules.some(
    (molecule) =>
      molecule.id !== moleculeId &&
      (molecule.inventoryLink?.inventoryItemGlobalId === inventoryItemGlobalId ||
        molecule.deletedInventoryLink?.inventoryItemGlobalId === inventoryItemGlobalId),
  );
}

function calculateProductYield(
  {
    actualAmount,
    coefficient,
    molecularWeight,
  }: Pick<EditableMolecule, "actualAmount"> & {
    coefficient: number;
    molecularWeight: number;
  },
  limitingReagentMoles: number,
): number | null {
  if (actualAmount === null || limitingReagentMoles <= 0) {
    return null;
  }

  const theoreticalMoles = limitingReagentMoles * coefficient;
  const theoreticalMass = theoreticalMoles * molecularWeight;

  if (theoreticalMass <= 0) {
    return null;
  }

  return actualAmount / theoreticalMass;
}

function calculateNonLimitingReagentExcess(
  {
    actualAmount,
    coefficient,
    molecularWeight,
  }: Pick<EditableMolecule, "actualAmount"> & {
    coefficient: number;
    molecularWeight: number;
  },
  limitingReagentMoles: number,
): number | null {
  if (actualAmount === null || limitingReagentMoles <= 0) {
    return null;
  }

  const actualMoles = calculateMoles(actualAmount, molecularWeight);

  if (actualMoles === null) {
    return null;
  }

  return actualMoles / coefficient / limitingReagentMoles - 1;
}

function calculateActualYieldOrExcess(molecule: EditableMolecule, limitingReagentMoles: number): number | null {
  if (molecule.coefficient === null || molecule.molecularWeight === null) {
    throw new Error("Cannot calculate yield or excess for molecule with missing coefficient or molecular weight");
  }

  if (molecule.coefficient <= 0) {
    return null;
  }

  if (molecule.role === "PRODUCT") {
    return calculateProductYield(
      {
        actualAmount: molecule.actualAmount,
        coefficient: molecule.coefficient,
        molecularWeight: molecule.molecularWeight,
      },
      limitingReagentMoles,
    );
  }

  if ((molecule.role === "REACTANT" || molecule.role === "AGENT") && !molecule.limitingReagent) {
    return calculateNonLimitingReagentExcess(
      {
        actualAmount: molecule.actualAmount,
        coefficient: molecule.coefficient,
        molecularWeight: molecule.molecularWeight,
      },
      limitingReagentMoles,
    );
  }

  return null;
}

function clearActualYieldAndExcess(molecules: ReadonlyArray<EditableMolecule>): ReadonlyArray<EditableMolecule> {
  return produce(molecules, (draftMolecules) => {
    for (const molecule of draftMolecules) {
      molecule.actualYield = null;
    }
  });
}

function updateYieldAndExcess(molecules: ReadonlyArray<EditableMolecule>): ReadonlyArray<EditableMolecule> {
  const limitingReagent = findLimitingReagent(molecules);
  if (!limitingReagent || limitingReagent.actualAmount === null || !isPositiveNumber(limitingReagent.coefficient)) {
    return clearActualYieldAndExcess(molecules);
  }

  const limitingReagentMoles =
    (calculateMoles(limitingReagent.actualAmount, limitingReagent.molecularWeight) ?? 0) / limitingReagent.coefficient;
  if (limitingReagentMoles <= 0) {
    return clearActualYieldAndExcess(molecules);
  }

  return produce(molecules, (draftMolecules) => {
    for (const molecule of draftMolecules) {
      molecule.actualYield = calculateActualYieldOrExcess(molecule, limitingReagentMoles);
    }
  });
}

function normaliseCoefficients(
  molecules: ReadonlyArray<EditableMolecule>,
  limitingReagent: EditableMolecule,
): ReadonlyArray<EditableMolecule> {
  const limitingCoefficient = limitingReagent.coefficient;
  if (!isPositiveNumber(limitingCoefficient)) {
    throw limitingEquivalentMustBePositiveError();
  }

  if (molecules.find((m) => m.coefficient === null)) {
    throw new Error("All molecules must have a valid coefficient");
  }

  return produce(molecules, (draftMolecules) => {
    for (const molecule of draftMolecules) {
      molecule.coefficient = (molecule.coefficient as number) / limitingCoefficient;
    }
  });
}

function applyMassByRatio(molecules: ReadonlyArray<EditableMolecule>, ratio: number | null) {
  if (ratio === null) {
    return molecules;
  }

  if (molecules.find((m) => m.coefficient === null || m.molecularWeight === null)) {
    throw new Error("All molecules must have valid coefficient and molecular weight to apply mass by ratio");
  }

  return produce(molecules, (draftMolecules) => {
    for (const molecule of draftMolecules) {
      const { coefficient, molecularWeight } = molecule;
      // @ts-expect-error These are pre-checked above
      molecule.mass = coefficient * ratio * molecularWeight;
    }
  });
}

/*
 * A previous Equivalent of 0 or null (legacy data) cannot be scaled from, so
 * the mass is derived from the limiting reagent instead, when there is one.
 */
function massForNewCoefficient(
  molecule: EditableMolecule,
  newCoefficient: number,
  limitingReagent: EditableMolecule | undefined,
): EditableMolecule["mass"] {
  if (isPositiveNumber(molecule.coefficient)) {
    return molecule.mass === null ? null : molecule.mass * (newCoefficient / molecule.coefficient);
  }
  if (!limitingReagent || limitingReagent.id === molecule.id || molecule.molecularWeight === null) {
    return molecule.mass;
  }
  const limitingMoles = calculateMoles(limitingReagent.mass, limitingReagent.molecularWeight);
  if (limitingMoles === null || !isPositiveNumber(limitingReagent.coefficient)) {
    return molecule.mass;
  }
  return ((newCoefficient * limitingMoles) / limitingReagent.coefficient) * molecule.molecularWeight;
}

type CalculateUpdatedMoleculesOptions = {
  allowRoleChange?: boolean;
};

function validateMoleculeImmutability(
  before: EditableMolecule,
  after: EditableMolecule,
  { allowRoleChange = false }: CalculateUpdatedMoleculesOptions = {},
) {
  if (before.id !== after.id) throw new Error("ID is an intrinsic property of the chemical and cannot be modified");
  if (before.name !== after.name)
    throw new Error("Name is an intrinsic property of the chemical and cannot be modified");
  if (before.molecularWeight !== after.molecularWeight)
    throw new Error("Molecular weight is an intrinsic property of the chemical and cannot be modified");
  if (before.formula !== after.formula)
    throw new Error("Chemical formula is an intrinsic property of the chemical and cannot be modified");
  if (before.smiles !== after.smiles)
    throw new Error("The SMILES representation is an intrinsic property of the chemical and cannot be modified");

  if (!allowRoleChange && before.role !== after.role)
    throw new Error("Modifying the role of a molecule is not supported");
  if (before.rsChemElement !== after.rsChemElement)
    throw new Error("Modifying the rsChemElement of a molecule is not supported");
}

/**
 * Calculates updated molecules based on stoichiometric relationships.
 *
 * CHEMISTRY BACKGROUND:
 * Stoichiometry is the calculation of quantities in chemical reactions.
 * - Reactants: chemicals that are consumed in the reaction
 * - Products: chemicals that are produced by the reaction
 * - Coefficients: numbers that show the ratio of molecules (e.g., 2H₂ + O₂ → 2H₂O means 2:1:2 ratio)
 * - Limiting reagent: the reactant that runs out first, determining how much product can be made
 * - Moles: a unit for counting molecules (like "dozen" but for chemistry)
 * - Molecular weight: how much one mole of a substance weighs
 *
 * This function handles:
 * - Storing changes to notes
 * - Optionally updating a molecule's role when the caller enables it
 * - Update moles when mass is changed
 * - Update mass when moles are changed
 * - Update actual moles when actual amount is changed
 * - Update actual amount when actual moles are changed
 * - Update limiting reagent when it is changed, normalising coefficients
 * - Update coefficients when they are changed, normalising coefficients
 * - Update yield/excess calculations for all molecules
 *
 * Note that this function assumes that only one property of one molecule has
 * been edited. This is important because some properties are interdependent,
 * such as mass, moles, and molecular weight.
 */
export function calculateUpdatedMolecules(
  allMolecules: ReadonlyArray<EditableMolecule>,
  editedRow: EditableMolecule,
  options: CalculateUpdatedMoleculesOptions = {},
): ReadonlyArray<EditableMolecule> {
  const beforeMolecule = allMolecules.find((m) => m.id === editedRow.id);
  if (!beforeMolecule) {
    throw new Error("Edited molecule not found");
  }

  validateMoleculeImmutability(beforeMolecule, editedRow, options);

  const applyChanges = (newProperties: Partial<EditableMolecule>, molecules = allMolecules) => {
    return produce(molecules, (draftMolecules) => {
      const editedMolecule = draftMolecules.find((m) => m.id === editedRow.id);
      if (editedMolecule) {
        Object.assign(editedMolecule, newProperties);
      }
    });
  };

  if (beforeMolecule.notes !== editedRow.notes) {
    return updateYieldAndExcess(applyChanges({ notes: editedRow.notes }));
  }

  if (beforeMolecule.role !== editedRow.role) {
    return updateYieldAndExcess(
      applyChanges({
        role: editedRow.role,
        limitingReagent: editedRow.role === "REACTANT" ? editedRow.limitingReagent : false,
      }),
    );
  }

  if (beforeMolecule.mass !== editedRow.mass) {
    if (editedRow.limitingReagent) {
      const limitingReagent = findLimitingReagent(allMolecules);
      if (!limitingReagent) throw new Error("No limiting reagent defined");
      if (!isPositiveNumber(limitingReagent.coefficient)) {
        throw limitingEquivalentMustBePositiveError();
      }
      const limitingReagentMoles = calculateMoles(editedRow.mass, limitingReagent.molecularWeight);
      const ratio = limitingReagentMoles === null ? null : limitingReagentMoles / limitingReagent.coefficient;
      return updateYieldAndExcess(applyChanges({ mass: editedRow.mass }, applyMassByRatio(allMolecules, ratio)));
    }
    return updateYieldAndExcess(applyChanges({ mass: editedRow.mass }));
  }

  if (editedRow.moles !== null) {
    if (beforeMolecule.molecularWeight === null) {
      throw new Error("Molecular weight is undefined");
    }
    const mass = editedRow.moles * beforeMolecule.molecularWeight;

    if (editedRow.limitingReagent) {
      const limitingReagent = findLimitingReagent(allMolecules);
      if (!limitingReagent) throw new Error("No limiting reagent defined");
      if (!isPositiveNumber(limitingReagent.coefficient)) {
        throw limitingEquivalentMustBePositiveError();
      }
      const ratio = editedRow.moles / limitingReagent.coefficient;

      return updateYieldAndExcess(applyChanges({ mass }, applyMassByRatio(allMolecules, ratio)));
    }
    return updateYieldAndExcess(applyChanges({ mass }));
  }

  if (beforeMolecule.actualAmount !== editedRow.actualAmount) {
    return updateYieldAndExcess(applyChanges({ actualAmount: editedRow.actualAmount }));
  }

  if (editedRow.actualMoles !== null) {
    if (beforeMolecule.molecularWeight === null) {
      throw new Error("Molecular weight is undefined");
    }

    return updateYieldAndExcess(
      applyChanges({
        actualAmount: editedRow.actualMoles * beforeMolecule.molecularWeight,
      }),
    );
  }

  if (beforeMolecule.limitingReagent !== editedRow.limitingReagent) {
    const updatedMolecules = applyChanges(
      { limitingReagent: editedRow.limitingReagent },
      produce(allMolecules, (draft) => {
        draft.forEach((m) => {
          m.limitingReagent = false;
        });
      }),
    );
    const newLimitingReagent = findLimitingReagent(updatedMolecules);
    if (!newLimitingReagent) {
      throw new Error("No limiting reagent found after update");
    }
    return updateYieldAndExcess(normaliseCoefficients(updatedMolecules, newLimitingReagent));
  }

  if (beforeMolecule.coefficient !== editedRow.coefficient) {
    const newCoefficient = editedRow.coefficient;
    if (!isPositiveNumber(newCoefficient)) {
      throw equivalentMustBePositiveError();
    }
    const limitingReagent = findLimitingReagent(allMolecules);
    const updatedMolecules = applyChanges({
      coefficient: newCoefficient,
      mass: massForNewCoefficient(beforeMolecule, newCoefficient, limitingReagent),
    });
    const newLimitingReagent = findLimitingReagent(updatedMolecules);
    if (!newLimitingReagent) {
      return updateYieldAndExcess(updatedMolecules);
    }
    return updateYieldAndExcess(normaliseCoefficients(updatedMolecules, newLimitingReagent));
  }

  return allMolecules;
}
