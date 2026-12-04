import { QueryClient, QueryClientProvider } from "@tanstack/react-query";
import { act, render, waitFor } from "@testing-library/react";
import React from "react";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import { setupRealAppI18n } from "@/__tests__/helpers/realI18n";
import { silenceConsole } from "@/__tests__/helpers/silenceConsole";
import { inventoryQueryKeys } from "@/modules/inventory/queries";
import { stoichiometryQueryKeys } from "@/modules/stoichiometry/queries";
import type { StoichiometryRequest } from "@/modules/stoichiometry/schema";
import AlertContext from "@/stores/contexts/Alert";
import AnalyticsContext from "@/stores/contexts/Analytics";
import type { EditableMolecule } from "@/tinyMCE/stoichiometry/types";
import {
  type RefreshedStoichiometry,
  useEditableStoichiometryTable,
} from "@/tinyMCE/stoichiometry/useEditableStoichiometryTable";
import { StoichiometryValidationError } from "@/tinyMCE/stoichiometry/utils";

const {
  createEditableMolecules,
  mockDeductStockMutateAsync,
  mockToEditableMolecules,
  mockDeleteStoichiometryMutateAsync,
  mockGetStoichiometry,
  mockGetMoleculeInfoMutateAsync,
  mockGetToken,
  mockUseOauthTokenQuery,
  mockRefreshedStoichiometry,
  mockStoichiometryQueryData,
  mockUseSubSampleQuantitiesQuery,
  mockUpdateStoichiometryMutateAsync,
} = vi.hoisted(() => ({
  createEditableMolecules: () => [
    {
      id: 5,
      rsChemElement: {
        id: 32771,
        parentId: null,
        ecatChemFileId: null,
        dataImage: null,
        chemElements: "C1C=CC=C1",
        smilesString: null,
        chemId: null,
        reactionId: null,
        rgroupId: null,
        metadata: null,
        chemElementsFormat: "MOL",
        creationDate: 1753964548126,
        imageFileProperty: null,
      },
      inventoryLink: {
        id: 501,
        inventoryItemGlobalId: "SS123",
        stockDeducted: false,
        stoichiometryMoleculeId: 5,
        quantity: {
          numericValue: 10,
          unitId: 7,
        },
      },
      savedInventoryLink: {
        id: 501,
        inventoryItemGlobalId: "SS123",
        stockDeducted: false,
        stoichiometryMoleculeId: 5,
        quantity: {
          numericValue: 10,
          unitId: 7,
        },
      },
      deletedInventoryLink: null,
      role: "REACTANT",
      formula: "C5 H6",
      name: "Cyclopentadiene",
      smiles: "C1C=CC=C1",
      coefficient: 2,
      molecularWeight: 1,
      mass: 10,
      moles: 10,
      actualAmount: 5,
      actualMoles: 5,
      actualYield: 5,
      limitingReagent: false,
      notes: null,
    },
    {
      id: 6,
      rsChemElement: {
        id: 32772,
        parentId: null,
        ecatChemFileId: null,
        dataImage: null,
        chemElements: "C1CCCCC1",
        smilesString: null,
        chemId: null,
        reactionId: null,
        rgroupId: null,
        metadata: null,
        chemElementsFormat: "MOL",
        creationDate: 1753964548127,
        imageFileProperty: null,
      },
      inventoryLink: {
        id: 502,
        inventoryItemGlobalId: "SS124",
        stockDeducted: false,
        stoichiometryMoleculeId: 6,
        quantity: {
          numericValue: 10,
          unitId: 7,
        },
      },
      savedInventoryLink: {
        id: 502,
        inventoryItemGlobalId: "SS124",
        stockDeducted: false,
        stoichiometryMoleculeId: 6,
        quantity: {
          numericValue: 10,
          unitId: 7,
        },
      },
      deletedInventoryLink: null,
      role: "PRODUCT",
      formula: "C6 H12",
      name: "Cyclopentane",
      smiles: "C1CCCCC1",
      coefficient: 3,
      molecularWeight: 1,
      mass: 10,
      moles: 10,
      actualAmount: 5,
      actualMoles: 5,
      actualYield: 5,
      limitingReagent: false,
      notes: null,
    },
    {
      id: 7,
      rsChemElement: {
        id: 32773,
        parentId: null,
        ecatChemFileId: null,
        dataImage: null,
        chemElements: "CCO",
        smilesString: null,
        chemId: null,
        reactionId: null,
        rgroupId: null,
        metadata: null,
        chemElementsFormat: "MOL",
        creationDate: 1753964548128,
        imageFileProperty: null,
      },
      inventoryLink: {
        id: 503,
        inventoryItemGlobalId: "SS125",
        stockDeducted: false,
        stoichiometryMoleculeId: 7,
        quantity: {
          numericValue: 25,
          unitId: 3,
        },
      },
      savedInventoryLink: {
        id: 503,
        inventoryItemGlobalId: "SS125",
        stockDeducted: false,
        stoichiometryMoleculeId: 7,
        quantity: {
          numericValue: 25,
          unitId: 3,
        },
      },
      deletedInventoryLink: null,
      role: "AGENT",
      formula: "C2 H6 O",
      name: "Ethanol",
      smiles: "CCO",
      coefficient: 1,
      molecularWeight: 46.07,
      mass: 5,
      moles: 0.109,
      actualAmount: 5,
      actualMoles: 0.109,
      actualYield: null,
      limitingReagent: false,
      notes: null,
    },
    {
      id: 8,
      rsChemElement: null,
      inventoryLink: null,
      savedInventoryLink: null,
      deletedInventoryLink: null,
      role: "AGENT",
      formula: "H2 O",
      name: "Water",
      smiles: "O",
      coefficient: 1,
      molecularWeight: 18.015,
      mass: 1,
      moles: null,
      actualAmount: null,
      actualMoles: null,
      actualYield: null,
      limitingReagent: false,
      notes: null,
    },
  ],
  mockDeductStockMutateAsync: vi.fn(),
  mockToEditableMolecules: vi.fn(),
  mockDeleteStoichiometryMutateAsync: vi.fn(),
  mockGetStoichiometry: vi.fn(),
  mockGetMoleculeInfoMutateAsync: vi.fn(),
  mockGetToken: vi.fn(),
  mockUseOauthTokenQuery: vi.fn(),
  mockRefreshedStoichiometry: {
    id: 9,
    revision: 4,
    molecules: [],
  },
  mockStoichiometryQueryData: {
    id: 3,
    revision: 1,
    molecules: [],
  },
  mockUseSubSampleQuantitiesQuery: vi.fn(
    () =>
      new Map([
        [
          "SS123",
          {
            status: "available",
            quantity: {
              numericValue: 4,
              unitId: 7,
            },
          },
        ],
        [
          "SS124",
          {
            status: "available",
            quantity: {
              numericValue: 10,
              unitId: 7,
            },
          },
        ],
        [
          "SS125",
          {
            status: "available",
            quantity: {
              numericValue: 25,
              unitId: 3,
            },
          },
        ],
      ]),
  ),
  mockUpdateStoichiometryMutateAsync: vi.fn(),
}));

const mockTrackEvent = vi.fn();
const mockAddAlert = vi.fn();

vi.mock("@/hooks/auth/useOauthToken", () => ({
  default: () => ({
    getToken: mockGetToken,
  }),
}));

vi.mock("@/modules/common/hooks/auth", () => ({
  useOauthTokenQuery: mockUseOauthTokenQuery,
}));

vi.mock("@/modules/inventory/queries", async () => {
  const actual = await vi.importActual<typeof import("@/modules/inventory/queries")>("@/modules/inventory/queries");

  return {
    ...actual,
    useSubSampleQuantitiesQuery: mockUseSubSampleQuantitiesQuery,
  };
});

vi.mock("@/modules/stoichiometry/mutations", () => ({
  useUpdateStoichiometryMutation: () => ({
    isPending: false,
    mutateAsync: mockUpdateStoichiometryMutateAsync,
  }),
  useDeductStockMutation: () => ({
    isPending: false,
    mutateAsync: mockDeductStockMutateAsync,
  }),
  useDeleteStoichiometryMutation: () => ({
    isPending: false,
    mutateAsync: mockDeleteStoichiometryMutateAsync,
  }),
  useGetMoleculeInfoMutation: () => ({
    isPending: false,
    mutateAsync: mockGetMoleculeInfoMutateAsync,
  }),
}));

vi.mock("@/modules/stoichiometry/queries", () => ({
  getStoichiometry: mockGetStoichiometry,
  stoichiometryQueryKeys: {
    all: ["rspace.api.stoichiometry"],
    byId: (stoichiometryId: number, revision?: number) => [
      "rspace.api.stoichiometry",
      "byId",
      stoichiometryId,
      revision ?? "latest",
    ],
  },
  useGetStoichiometryQuery: () => ({
    data: mockStoichiometryQueryData,
    isFetching: false,
  }),
}));

vi.mock("@/tinyMCE/stoichiometry/editableMolecules", () => ({
  toEditableMolecules: () => mockToEditableMolecules(),
}));

function HookHarness({
  onValue,
  activeChemId = null,
  onStoichiometryRefreshed,
}: {
  onValue: (value: ReturnType<typeof useEditableStoichiometryTable>) => void;
  activeChemId?: number | null;
  onStoichiometryRefreshed?: (stoichiometry: RefreshedStoichiometry) => void;
}) {
  const value = useEditableStoichiometryTable({
    stoichiometryId: 3,
    stoichiometryRevision: 1,
    activeChemId,
    onStoichiometryRefreshed,
  });

  React.useEffect(() => {
    onValue(value);
  }, [onValue, value]);

  return null;
}

function renderWithProviders({
  queryClient,
  onValue,
  activeChemId,
  onStoichiometryRefreshed,
}: {
  queryClient: QueryClient;
  onValue: (value: ReturnType<typeof useEditableStoichiometryTable>) => void;
  activeChemId?: number | null;
  onStoichiometryRefreshed?: (stoichiometry: RefreshedStoichiometry) => void;
}) {
  return render(
    <AlertContext.Provider value={{ addAlert: mockAddAlert, removeAlert: vi.fn() }}>
      <AnalyticsContext.Provider
        value={{
          isAvailable: true,
          trackEvent: mockTrackEvent,
        }}
      >
        <QueryClientProvider client={queryClient}>
          <HookHarness
            onValue={onValue}
            activeChemId={activeChemId}
            onStoichiometryRefreshed={onStoichiometryRefreshed}
          />
        </QueryClientProvider>
      </AnalyticsContext.Provider>
    </AlertContext.Provider>,
  );
}

describe("useEditableStoichiometryTable", () => {
  beforeEach(() => {
    mockUpdateStoichiometryMutateAsync.mockReset();
    mockDeductStockMutateAsync.mockReset();
    mockDeleteStoichiometryMutateAsync.mockReset();
    mockGetStoichiometry.mockReset();
    mockGetMoleculeInfoMutateAsync.mockReset();
    mockGetToken.mockReset();
    mockUseOauthTokenQuery.mockReset();
    mockUseSubSampleQuantitiesQuery.mockClear();
    mockDeductStockMutateAsync.mockResolvedValue({
      stoichiometryId: 9,
      revisionNumber: 4,
      results: [{ linkId: 502, success: true }],
    });
    mockGetToken.mockResolvedValue("resolved-token");
    mockUseOauthTokenQuery.mockReturnValue({ data: "inventory-token" });
    mockUpdateStoichiometryMutateAsync.mockResolvedValue({ revision: 2 });
    mockGetStoichiometry.mockResolvedValue(mockRefreshedStoichiometry);
    mockTrackEvent.mockReset();
    mockAddAlert.mockReset();
    mockToEditableMolecules.mockReset();
    mockToEditableMolecules.mockImplementation(createEditableMolecules);
  });

  it("gets the inventory token from useOauthTokenQuery before calling the sub-sample quantity hook", async () => {
    const queryClient = new QueryClient({
      defaultOptions: {
        queries: { retry: false },
        mutations: { retry: false },
      },
    });

    render(
      <QueryClientProvider client={queryClient}>
        <HookHarness onValue={() => {}} />
      </QueryClientProvider>,
    );

    await waitFor(() => {
      expect(mockUseSubSampleQuantitiesQuery).toHaveBeenLastCalledWith({
        inventoryItemGlobalIds: ["SS123", "SS124", "SS125"],
        token: "inventory-token",
      });
    });
  });

  it("assigns numeric temporary ids when reagent additions overlap", async () => {
    let now = 1712712000000;
    vi.spyOn(Date, "now").mockImplementation(() => now++);
    const queryClient = new QueryClient({
      defaultOptions: {
        queries: { retry: false },
        mutations: { retry: false },
      },
    });
    let latestValue: ReturnType<typeof useEditableStoichiometryTable> | null = null;
    let resolveFirstRequest: ((value: { molecularWeight: number; formula: string }) => void) | null = null;
    let resolveSecondRequest: ((value: { molecularWeight: number; formula: string }) => void) | null = null;

    mockGetMoleculeInfoMutateAsync
      .mockImplementationOnce(
        () =>
          new Promise((resolve) => {
            resolveFirstRequest = resolve;
          }),
      )
      .mockImplementationOnce(
        () =>
          new Promise((resolve) => {
            resolveSecondRequest = resolve;
          }),
      );

    render(
      <QueryClientProvider client={queryClient}>
        <HookHarness
          onValue={(value) => {
            latestValue = value;
          }}
        />
      </QueryClientProvider>,
    );

    await waitFor(() => {
      expect(latestValue?.allMolecules).toHaveLength(4);
    });

    act(() => {
      void latestValue?.tableController.addReagent("O", "New Water", "manual");
      void latestValue?.tableController.addReagent("CC(=O)O", "Acetic acid", "manual");
    });

    act(() => {
      resolveSecondRequest?.({ molecularWeight: 60.052, formula: "C2H4O2" });
    });
    act(() => {
      resolveFirstRequest?.({ molecularWeight: 18.015, formula: "H2O" });
    });

    await waitFor(() => {
      expect(latestValue?.allMolecules).toHaveLength(6);
    });

    // biome-ignore lint/style/noNonNullAssertion: latestValue is set asynchronously before this access
    const addedReagents = latestValue!.allMolecules.filter(
      ({ name, id }) => (name === "New Water" || name === "Acetic acid") && typeof id === "number",
    );

    expect(addedReagents).toHaveLength(2);
    expect(addedReagents.map(({ id }) => id)).toEqual(expect.arrayContaining([expect.any(Number), expect.any(Number)]));
    expect(new Set(addedReagents.map(({ id }) => id)).size).toBe(2);
    expect(addedReagents.every(({ id }) => id < 0)).toBe(true);
  });

  it("allows role changes through processRowUpdate when there is no active chem id", async () => {
    const queryClient = new QueryClient({
      defaultOptions: {
        queries: { retry: false },
        mutations: { retry: false },
      },
    });
    let latestValue: ReturnType<typeof useEditableStoichiometryTable> | null = null;

    renderWithProviders({
      queryClient,
      onValue: (value) => {
        latestValue = value;
      },
    });

    await waitFor(() => {
      expect(latestValue?.allMolecules).toHaveLength(4);
    });

    // biome-ignore lint/style/noNonNullAssertion: latestValue is set asynchronously before this access
    const originalRow = latestValue!.allMolecules.find(({ id }) => id === 6)!;
    let updatedRow: EditableMolecule | undefined;

    act(() => {
      updatedRow = latestValue?.tableController.processRowUpdate({ ...originalRow, role: "REACTANT" }, originalRow);
    });

    await waitFor(() => {
      expect(latestValue?.allMolecules.find(({ id }) => id === 6)?.role).toBe("REACTANT");
    });
    expect(updatedRow?.role).toBe("REACTANT");
  });

  it("keeps role changes blocked through processRowUpdate when an active chem id is present", async () => {
    const queryClient = new QueryClient({
      defaultOptions: {
        queries: { retry: false },
        mutations: { retry: false },
      },
    });
    let latestValue: ReturnType<typeof useEditableStoichiometryTable> | null = null;

    renderWithProviders({
      queryClient,
      activeChemId: 123,
      onValue: (value) => {
        latestValue = value;
      },
    });

    await waitFor(() => {
      expect(latestValue?.allMolecules).toHaveLength(4);
    });

    // biome-ignore lint/style/noNonNullAssertion: latestValue is set asynchronously before this access
    const originalRow = latestValue!.allMolecules.find(({ id }) => id === 6)!;

    expect(() =>
      latestValue?.tableController.processRowUpdate({ ...originalRow, role: "REACTANT" }, originalRow),
    ).toThrow("Modifying the role of a molecule is not supported");
    // biome-ignore lint/style/noNonNullAssertion: latestValue is set asynchronously before this access
    expect(latestValue!.allMolecules.find(({ id }) => id === 6)?.role).toBe("PRODUCT");
  });

  describe("in English", () => {
    setupRealAppI18n();

    it.each([
      { field: "coefficient", label: "Equivalent" },
      { field: "mass", label: "Mass (g)" },
      { field: "actualAmount", label: "Actual Mass (g)" },
    ] as const)("rejects a negative $field with a validation error naming the column", async ({ field, label }) => {
      const queryClient = new QueryClient();
      let latestValue: ReturnType<typeof useEditableStoichiometryTable> | null = null;

      renderWithProviders({
        queryClient,
        onValue: (value) => {
          latestValue = value;
        },
      });

      await waitFor(() => {
        expect(latestValue?.allMolecules).toHaveLength(4);
      });

      // biome-ignore lint/style/noNonNullAssertion: latestValue is set asynchronously before this access
      const originalRow = latestValue!.allMolecules.find(({ id }) => id === 5)!;
      // biome-ignore lint/style/noNonNullAssertion: latestValue is set asynchronously before this access
      const { tableController } = latestValue!;
      let thrown: unknown;
      try {
        tableController.processRowUpdate({ ...originalRow, [field]: -1 }, originalRow);
      } catch (error) {
        thrown = error;
      }

      expect(thrown).toBeInstanceOf(StoichiometryValidationError);
      expect((thrown as Error).message).toBe(`${label} cannot be negative.`);
      // biome-ignore lint/style/noNonNullAssertion: latestValue is set asynchronously before this access
      expect(latestValue!.allMolecules.find(({ id }) => id === 5)).toEqual(originalRow);
    });
  });

  it("shows a validation error's message in an error alert", async () => {
    const queryClient = new QueryClient();
    let latestValue: ReturnType<typeof useEditableStoichiometryTable> | null = null;

    renderWithProviders({
      queryClient,
      onValue: (value) => {
        latestValue = value;
      },
    });

    await waitFor(() => {
      expect(latestValue).not.toBeNull();
    });

    act(() => {
      latestValue?.tableController.handleRowUpdateError(new StoichiometryValidationError("Equivalent must be > 0"));
    });

    expect(mockAddAlert).toHaveBeenCalledWith(
      expect.objectContaining({
        variant: "error",
        title: "common:stoichiometry.table.rowUpdateErrorTitle",
        message: "Equivalent must be > 0",
      }),
    );
  });

  it("shows a generic error alert for an unexpected row update error", async () => {
    const queryClient = new QueryClient();
    const restoreConsole = silenceConsole(["error"], ["Error updating row:"]);
    let latestValue: ReturnType<typeof useEditableStoichiometryTable> | null = null;

    try {
      renderWithProviders({
        queryClient,
        onValue: (value) => {
          latestValue = value;
        },
      });

      await waitFor(() => {
        expect(latestValue).not.toBeNull();
      });

      act(() => {
        latestValue?.tableController.handleRowUpdateError(new Error("internal detail"));
      });

      expect(mockAddAlert).toHaveBeenCalledWith(
        expect.objectContaining({
          variant: "error",
          message: "common:stoichiometry.table.rowUpdateUnexpectedError",
        }),
      );
    } finally {
      restoreConsole();
    }
  });

  it("alerts and keeps the table when a reactant with an Equivalent of 0 is selected as limiting", async () => {
    mockToEditableMolecules.mockImplementation(() =>
      createEditableMolecules().map((molecule) =>
        molecule.id === 5 ? { ...molecule, coefficient: 0, moles: null, actualMoles: null } : molecule,
      ),
    );
    const queryClient = new QueryClient();
    let latestValue: ReturnType<typeof useEditableStoichiometryTable> | null = null;

    renderWithProviders({
      queryClient,
      onValue: (value) => {
        latestValue = value;
      },
    });

    await waitFor(() => {
      expect(latestValue?.allMolecules).toHaveLength(4);
    });

    // biome-ignore lint/style/noNonNullAssertion: latestValue is set asynchronously before this access
    const reactant = latestValue!.allMolecules.find(({ id }) => id === 5)!;

    act(() => {
      latestValue?.tableController.selectLimitingReagent(reactant);
    });

    expect(mockAddAlert).toHaveBeenCalledWith(
      expect.objectContaining({
        variant: "error",
        message: "common:stoichiometry.table.validation.limitingEquivalentMustBeGreaterThanZero",
      }),
    );
    // biome-ignore lint/style/noNonNullAssertion: latestValue is set asynchronously before this access
    expect(latestValue!.allMolecules.find(({ id }) => id === 5)?.limitingReagent).toBe(false);
  });

  it.each([
    { label: "reactant", moleculeId: 5 },
    { label: "product", moleculeId: 6 },
  ])("allows deleting $label molecules when there is no active chem id", async ({ moleculeId }) => {
    const queryClient = new QueryClient({
      defaultOptions: {
        queries: { retry: false },
        mutations: { retry: false },
      },
    });
    let latestValue: ReturnType<typeof useEditableStoichiometryTable> | null = null;

    renderWithProviders({
      queryClient,
      onValue: (value) => {
        latestValue = value;
      },
    });

    await waitFor(() => {
      expect(latestValue?.allMolecules).toHaveLength(4);
    });

    act(() => {
      latestValue?.tableController.deleteReagent(moleculeId);
    });

    await waitFor(() => {
      expect(latestValue?.allMolecules).toHaveLength(3);
    });
    // biome-ignore lint/style/noNonNullAssertion: latestValue is set asynchronously before this access
    const remainingMolecules = latestValue!.allMolecules;
    expect(remainingMolecules.find(({ id }) => id === moleculeId)).toBeUndefined();
  });

  it.each([
    { label: "reactant", moleculeId: 5 },
    { label: "product", moleculeId: 6 },
  ])("keeps $label molecules when an active chem id is present", async ({ moleculeId }) => {
    const queryClient = new QueryClient({
      defaultOptions: {
        queries: { retry: false },
        mutations: { retry: false },
      },
    });
    let latestValue: ReturnType<typeof useEditableStoichiometryTable> | null = null;

    renderWithProviders({
      queryClient,
      activeChemId: 123,
      onValue: (value) => {
        latestValue = value;
      },
    });

    await waitFor(() => {
      expect(latestValue?.allMolecules).toHaveLength(4);
    });

    act(() => {
      latestValue?.tableController.deleteReagent(moleculeId);
    });

    // biome-ignore lint/style/noNonNullAssertion: latestValue is set asynchronously before this access
    const moleculesAfterDeleteAttempt = latestValue!.allMolecules;
    expect(moleculesAfterDeleteAttempt).toHaveLength(4);
    expect(moleculesAfterDeleteAttempt.find(({ id }) => id === moleculeId)).toBeDefined();
  });

  it("still allows deleting agent molecules when an active chem id is present", async () => {
    const queryClient = new QueryClient({
      defaultOptions: {
        queries: { retry: false },
        mutations: { retry: false },
      },
    });
    let latestValue: ReturnType<typeof useEditableStoichiometryTable> | null = null;

    renderWithProviders({
      queryClient,
      activeChemId: 123,
      onValue: (value) => {
        latestValue = value;
      },
    });

    await waitFor(() => {
      expect(latestValue?.allMolecules).toHaveLength(4);
    });

    act(() => {
      latestValue?.tableController.deleteReagent(7);
    });

    await waitFor(() => {
      expect(latestValue?.allMolecules).toHaveLength(3);
    });
    // biome-ignore lint/style/noNonNullAssertion: latestValue is set asynchronously before this access
    expect(latestValue!.allMolecules.find(({ id }) => id === 7)).toBeUndefined();
  });

  afterEach(() => {
    vi.restoreAllMocks();
  });

  it("soft-deletes saved inventory links, blocks replacement until undo, and restores them on undo", async () => {
    const queryClient = new QueryClient({
      defaultOptions: {
        queries: { retry: false },
        mutations: { retry: false },
      },
    });
    let latestValue: ReturnType<typeof useEditableStoichiometryTable> | null = null;

    render(
      <QueryClientProvider client={queryClient}>
        <HookHarness
          onValue={(value) => {
            latestValue = value;
          }}
        />
      </QueryClientProvider>,
    );

    await waitFor(() => {
      expect(latestValue?.allMolecules).toHaveLength(4);
    });
    // biome-ignore lint/style/noNonNullAssertion: latestValue is set asynchronously before this access
    expect(latestValue!.hasChanges).toBe(false);

    act(() => {
      latestValue?.tableController.removeInventoryLink(5);
    });

    await waitFor(() => {
      expect(latestValue?.allMolecules.find((molecule) => molecule.id === 5)).toMatchObject({
        inventoryLink: null,
        deletedInventoryLink: {
          inventoryItemGlobalId: "SS123",
        },
      });
      expect(latestValue?.hasChanges).toBe(true);
    });

    act(() => {
      latestValue?.tableController.pickInventoryLink(5, 999, "SS999");
    });

    // biome-ignore lint/style/noNonNullAssertion: latestValue is set asynchronously before this access
    expect(latestValue!.allMolecules.find((molecule) => molecule.id === 5)).toMatchObject({
      inventoryLink: null,
      deletedInventoryLink: {
        inventoryItemGlobalId: "SS123",
      },
    });

    act(() => {
      latestValue?.tableController.undoRemoveInventoryLink(5);
    });

    await waitFor(() => {
      expect(latestValue?.allMolecules.find((molecule) => molecule.id === 5)).toMatchObject({
        inventoryLink: {
          inventoryItemGlobalId: "SS123",
        },
        deletedInventoryLink: null,
      });
      expect(latestValue?.hasChanges).toBe(false);
    });
  });

  it("removes newly added unsaved inventory links immediately without entering deleted placeholder state", async () => {
    const queryClient = new QueryClient({
      defaultOptions: {
        queries: { retry: false },
        mutations: { retry: false },
      },
    });
    let latestValue: ReturnType<typeof useEditableStoichiometryTable> | null = null;

    render(
      <QueryClientProvider client={queryClient}>
        <HookHarness
          onValue={(value) => {
            latestValue = value;
          }}
        />
      </QueryClientProvider>,
    );

    await waitFor(() => {
      expect(latestValue?.allMolecules).toHaveLength(4);
    });
    // biome-ignore lint/style/noNonNullAssertion: latestValue is set asynchronously before this access
    expect(latestValue!.hasChanges).toBe(false);

    act(() => {
      latestValue?.tableController.pickInventoryLink(8, 999, "SS999");
    });

    await waitFor(() => {
      expect(latestValue?.allMolecules.find((molecule) => molecule.id === 8)).toMatchObject({
        inventoryLink: {
          inventoryItemGlobalId: "SS999",
        },
        deletedInventoryLink: null,
      });
      expect(latestValue?.hasChanges).toBe(true);
    });

    act(() => {
      latestValue?.tableController.removeInventoryLink(8);
    });

    await waitFor(() => {
      expect(latestValue?.allMolecules.find((molecule) => molecule.id === 8)).toMatchObject({
        inventoryLink: null,
        deletedInventoryLink: null,
      });
      expect(latestValue?.hasChanges).toBe(false);
    });
  });

  it("tracks analytics when a new inventory link is added", async () => {
    const queryClient = new QueryClient({
      defaultOptions: {
        queries: { retry: false },
        mutations: { retry: false },
      },
    });
    let latestValue: ReturnType<typeof useEditableStoichiometryTable> | null = null;

    renderWithProviders({
      queryClient,
      onValue: (value) => {
        latestValue = value;
      },
    });

    await waitFor(() => {
      expect(latestValue?.allMolecules).toHaveLength(4);
    });

    act(() => {
      latestValue?.tableController.pickInventoryLink(8, 999, "SS999");
    });

    expect(mockTrackEvent).toHaveBeenCalledWith(
      "user:add:stoichiometry:inventory_link",
      expect.objectContaining({
        stoichiometryId: 3,
        moleculeId: 8,
        moleculeName: "Water",
        moleculeRole: "AGENT",
        inventoryItemGlobalId: "SS999",
        inventoryLinkId: 999,
        previousInventoryItemGlobalId: null,
      }),
    );
  });

  it("tracks analytics when an inventory link is removed", async () => {
    const queryClient = new QueryClient({
      defaultOptions: {
        queries: { retry: false },
        mutations: { retry: false },
      },
    });
    let latestValue: ReturnType<typeof useEditableStoichiometryTable> | null = null;

    renderWithProviders({
      queryClient,
      onValue: (value) => {
        latestValue = value;
      },
    });

    await waitFor(() => {
      expect(latestValue?.allMolecules).toHaveLength(4);
    });

    act(() => {
      latestValue?.tableController.removeInventoryLink(5);
    });

    expect(mockTrackEvent).toHaveBeenCalledWith(
      "user:remove:stoichiometry:inventory_link",
      expect.objectContaining({
        stoichiometryId: 3,
        moleculeId: 5,
        moleculeName: "Cyclopentadiene",
        moleculeRole: "REACTANT",
        inventoryItemGlobalId: "SS123",
        inventoryLinkId: 501,
        wasSavedLink: true,
        stockDeducted: false,
      }),
    );
  });

  it("serializes soft-deleted saved links as null and clears temporary deleted state after save", async () => {
    const queryClient = new QueryClient({
      defaultOptions: {
        queries: { retry: false },
        mutations: { retry: false },
      },
    });
    let latestValue: ReturnType<typeof useEditableStoichiometryTable> | null = null;

    render(
      <QueryClientProvider client={queryClient}>
        <HookHarness
          onValue={(value) => {
            latestValue = value;
          }}
        />
      </QueryClientProvider>,
    );

    await waitFor(() => {
      expect(latestValue?.allMolecules).toHaveLength(4);
    });

    act(() => {
      latestValue?.tableController.removeInventoryLink(5);
    });

    await act(async () => {
      await latestValue?.save();
    });

    const updateRequest = mockUpdateStoichiometryMutateAsync.mock.calls[0]?.[0] as
      | {
          stoichiometryId: number;
          stoichiometryData: StoichiometryRequest;
        }
      | undefined;

    expect(updateRequest?.stoichiometryId).toBe(3);
    expect(updateRequest?.stoichiometryData.id).toBe(3);
    expect(
      updateRequest?.stoichiometryData.molecules.find((molecule) => "id" in molecule && molecule.id === 5),
    ).toMatchObject({
      id: 5,
      inventoryLink: null,
    });
    // biome-ignore lint/style/noNonNullAssertion: latestValue is set asynchronously before this access
    expect(latestValue!.allMolecules.find((molecule) => molecule.id === 5)).toMatchObject({
      inventoryLink: null,
      savedInventoryLink: null,
      deletedInventoryLink: null,
    });
  });

  it("saves the selected role for a newly added molecule", async () => {
    const queryClient = new QueryClient({
      defaultOptions: {
        queries: { retry: false },
        mutations: { retry: false },
      },
    });
    let latestValue: ReturnType<typeof useEditableStoichiometryTable> | null = null;

    mockGetMoleculeInfoMutateAsync.mockResolvedValueOnce({
      molecularWeight: 18.015,
      formula: "H2O",
    });

    renderWithProviders({
      queryClient,
      onValue: (value) => {
        latestValue = value;
      },
    });

    await waitFor(() => {
      expect(latestValue?.allMolecules).toHaveLength(4);
    });

    await act(async () => {
      await latestValue?.tableController.addReagent("O", "New Water", "manual");
    });

    let newMolecule: EditableMolecule | undefined;
    await waitFor(() => {
      newMolecule = latestValue?.allMolecules.find(({ name }) => name === "New Water");
      expect(newMolecule).toBeDefined();
    });

    act(() => {
      // biome-ignore lint/style/noNonNullAssertion: initial biome migration
      latestValue?.tableController.processRowUpdate({ ...newMolecule!, role: "PRODUCT" }, newMolecule!);
    });

    await act(async () => {
      await latestValue?.save();
    });

    const updateRequest = mockUpdateStoichiometryMutateAsync.mock.calls.at(-1)?.[0] as
      | {
          stoichiometryId: number;
          stoichiometryData: StoichiometryRequest;
        }
      | undefined;

    expect(
      updateRequest?.stoichiometryData.molecules.find(
        (molecule) => !("id" in molecule) && molecule.name === "New Water",
      ),
    ).toMatchObject({
      name: "New Water",
      smiles: "O",
      role: "PRODUCT",
    });
  });

  it("refreshes stoichiometry and seeds the returned query key after a successful stock deduction", async () => {
    const queryClient = new QueryClient({
      defaultOptions: {
        queries: { retry: false },
        mutations: { retry: false },
      },
    });
    const invalidateQueriesSpy = vi.spyOn(queryClient, "invalidateQueries");
    const onStoichiometryRefreshed = vi.fn();
    let latestValue: ReturnType<typeof useEditableStoichiometryTable> | null = null;

    renderWithProviders({
      queryClient,
      onStoichiometryRefreshed,
      onValue: (value) => {
        latestValue = value;
      },
    });

    await waitFor(() => {
      expect(latestValue?.allMolecules).toHaveLength(4);
    });

    let result:
      | Awaited<ReturnType<ReturnType<typeof useEditableStoichiometryTable>["tableController"]["updateInventoryStock"]>>
      | undefined;

    await act(async () => {
      result = await latestValue?.tableController.updateInventoryStock([6]);
    });

    expect(result).toEqual({
      refreshedStoichiometry: {
        id: 9,
        revision: 4,
      },
      results: [
        {
          moleculeId: 6,
          moleculeName: "Cyclopentane",
          success: true,
          errorMessage: null,
        },
      ],
    });
    expect(mockDeductStockMutateAsync).toHaveBeenCalledWith({
      stoichiometryId: 3,
      linkIds: [502],
    });
    expect(mockGetStoichiometry).toHaveBeenCalledWith({
      stoichiometryId: 9,
      revision: 4,
      token: "resolved-token",
    });
    expect(onStoichiometryRefreshed).toHaveBeenCalledWith({
      id: 9,
      revision: 4,
    });
    expect(queryClient.getQueryData(stoichiometryQueryKeys.byId(9, 4))).toEqual(mockRefreshedStoichiometry);
    expect(invalidateQueriesSpy).toHaveBeenCalledTimes(2);

    expect(invalidateQueriesSpy.mock.calls[0]?.[0]).toMatchObject({
      queryKey: stoichiometryQueryKeys.all,
    });

    const queryFilters = invalidateQueriesSpy.mock.calls[1]?.[0];
    const matchesQueryFilter = (queryKey: readonly unknown[]) => queryFilters?.predicate?.({ queryKey } as never);

    expect(queryFilters).toMatchObject({
      queryKey: inventoryQueryKeys.all,
    });
    expect(matchesQueryFilter(inventoryQueryKeys.subSampleQuantity("SS123"))).toBe(true);
    expect(matchesQueryFilter(inventoryQueryKeys.subSampleQuantity("SS124"))).toBe(true);
    expect(matchesQueryFilter(inventoryQueryKeys.subSampleQuantity("SS125"))).toBe(true);
    expect(matchesQueryFilter(inventoryQueryKeys.subSampleQuantity("SS999"))).toBe(false);
    expect(mockTrackEvent).toHaveBeenCalledWith(
      "user:decrement:stoichiometry:inventory_stock",
      expect.objectContaining({
        stoichiometryId: 3,
        moleculeId: 6,
        moleculeName: "Cyclopentane",
        moleculeRole: "PRODUCT",
        inventoryItemGlobalId: "SS124",
        inventoryLinkId: 502,
        success: true,
        errorMessage: null,
      }),
    );
  });

  it("refreshes stoichiometry even when the deductStock response contains failed deductions", async () => {
    const queryClient = new QueryClient({
      defaultOptions: {
        queries: { retry: false },
        mutations: { retry: false },
      },
    });
    let latestValue: ReturnType<typeof useEditableStoichiometryTable> | null = null;

    mockDeductStockMutateAsync.mockResolvedValueOnce({
      stoichiometryId: 11,
      revisionNumber: 7,
      results: [
        {
          linkId: 502,
          success: false,
          errorMessage: "Insufficient stock",
        },
      ],
    });
    mockGetStoichiometry.mockResolvedValueOnce({
      id: 11,
      revision: 7,
      molecules: [],
    });

    render(
      <QueryClientProvider client={queryClient}>
        <HookHarness
          onValue={(value) => {
            latestValue = value;
          }}
        />
      </QueryClientProvider>,
    );

    await waitFor(() => {
      expect(latestValue?.allMolecules).toHaveLength(4);
    });

    let result:
      | Awaited<ReturnType<ReturnType<typeof useEditableStoichiometryTable>["tableController"]["updateInventoryStock"]>>
      | undefined;

    await act(async () => {
      result = await latestValue?.tableController.updateInventoryStock([6]);
    });

    expect(result).toEqual({
      refreshedStoichiometry: {
        id: 11,
        revision: 7,
      },
      results: [
        {
          moleculeId: 6,
          moleculeName: "Cyclopentane",
          success: false,
          errorMessage: "Insufficient stock",
        },
      ],
    });
    expect(mockGetStoichiometry).toHaveBeenCalledWith({
      stoichiometryId: 11,
      revision: 7,
      token: "resolved-token",
    });
    expect(queryClient.getQueryData(stoichiometryQueryKeys.byId(11, 7))).toEqual({
      id: 11,
      revision: 7,
      molecules: [],
    });
  });

  it("includes PubChem-supplied molecular weight in the request payload for newly-added reagents", async () => {
    const queryClient = new QueryClient({
      defaultOptions: {
        queries: { retry: false },
        mutations: { retry: false },
      },
    });
    let latestValue: ReturnType<typeof useEditableStoichiometryTable> | null = null;

    // Simulates the PubChem import path: the molecule-info lookup resolves
    // with a molecular weight that drives the table grid's MW column and
    // mole / yield calculations, and a chemical formula. Both are intrinsic
    // properties the backend persists from the request payload (it does not
    // derive them from SMILES), so the request must carry them through.
    mockGetMoleculeInfoMutateAsync.mockResolvedValueOnce({
      molecularWeight: 18.015,
      formula: "H2O",
    });

    mockUpdateStoichiometryMutateAsync.mockResolvedValueOnce({
      id: 3,
      revision: 2,
      molecules: [],
    });

    renderWithProviders({
      queryClient,
      onValue: (value) => {
        latestValue = value;
      },
    });

    await waitFor(() => {
      expect(latestValue?.allMolecules).toHaveLength(4);
    });

    await act(async () => {
      await latestValue?.tableController.addReagent("O", "New Water", "pubchem");
    });

    await waitFor(() => {
      expect(latestValue?.allMolecules).toHaveLength(5);
    });

    await act(async () => {
      await latestValue?.save();
    });

    const saveCall = mockUpdateStoichiometryMutateAsync.mock.calls.at(-1)?.[0] as
      | { stoichiometryData: StoichiometryRequest }
      | undefined;
    const newReagent = saveCall?.stoichiometryData.molecules.find((m) => !("id" in m) && m.name === "New Water");

    expect(newReagent).toBeDefined();
    expect(newReagent).toMatchObject({
      name: "New Water",
      smiles: "O",
      molecularWeight: 18.015,
      formula: "H2O",
    });
  });

  it("allows stock deduction to proceed even when the link was already marked as deducted", async () => {
    const queryClient = new QueryClient({
      defaultOptions: {
        queries: { retry: false },
        mutations: { retry: false },
      },
    });
    let latestValue: ReturnType<typeof useEditableStoichiometryTable> | null = null;

    render(
      <QueryClientProvider client={queryClient}>
        <HookHarness
          onValue={(value) => {
            latestValue = value;
          }}
        />
      </QueryClientProvider>,
    );

    await waitFor(() => {
      expect(latestValue?.allMolecules).toHaveLength(4);
    });

    act(() => {
      const molecule = latestValue?.allMolecules.find(({ id }) => id === 6);
      if (!molecule?.inventoryLink) {
        throw new Error("Cyclopentane inventory link not found");
      }
      molecule.inventoryLink.stockDeducted = true;
    });

    await act(async () => {
      await latestValue?.tableController.updateInventoryStock([6]);
    });

    expect(mockDeductStockMutateAsync).toHaveBeenCalledWith({
      stoichiometryId: 3,
      linkIds: [502],
    });
  });
});
