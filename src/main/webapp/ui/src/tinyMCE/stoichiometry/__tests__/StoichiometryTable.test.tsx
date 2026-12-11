import { render, screen, waitFor } from "@testing-library/react";
import type React from "react";
import { beforeEach, describe, expect, it, vi } from "vitest";
import { expectAccessible } from "@/__tests__/accessibility";
import { setupRealAppI18n } from "@/__tests__/helpers/realI18n";
// eslint-disable-next-line vitest/no-mocks-import
import "@/__tests__/__mocks__/matchMedia";
// useOauthToken: needed by the static read-only table and the editable hook.
// eslint-disable-next-line vitest/no-mocks-import
import "@/__tests__/__mocks__/useOauthToken";
import MockAdapter from "axios-mock-adapter";
import * as Jwt from "jsonwebtoken";
import { HttpResponse, http } from "msw/http";
import { uiNavigationData } from "@/__tests__/helpers/appChrome";
import { server } from "@/__tests__/mswServer";
import axios from "@/common/axios";
import StoichiometryTable from "@/tinyMCE/stoichiometry/StoichiometryTable";
import {
  type StoichiometryTableController,
  StoichiometryTableControllerProvider,
} from "@/tinyMCE/stoichiometry/StoichiometryTableControllerContext";
import type { EditableMolecule } from "@/tinyMCE/stoichiometry/types";
import { StoichiometryTableWithDataStory } from "./StoichiometryTable.story";

/*
 * The data story renders the full app chrome (AppBar -> HelpDocs), which makes
 * axios calls (e.g. livechatProperties, uiNavigationData) that are not part of
 * what these tests assert. Without a stub they reject with "Network Error" and
 * surface as unhandled rejections that fail the run. A catch-all axios adapter
 * resolves them; fetch-based requests are handled separately by routeNetwork().
 */
const mockAxios = new MockAdapter(axios);

/*
 * The two wrapper-isolation tests below assert on spies for the grid and
 * static table, and on a simplified loading dialog. The remaining integration
 * tests render the real component tree (via the data story) against the vitest
 * `@mui/x-data-grid` stub, so the mocks delegate to the real implementations
 * unless a test opts in to the stubbed behaviour.
 */
const stoichiometryTableGridSpy = vi.fn();
const staticStoichiometryTableSpy = vi.fn();
const useWrapperStubs = { current: false };

vi.mock("@/tinyMCE/stoichiometry/table/StoichiometryTableGrid", async () => {
  const actual = await vi.importActual<typeof import("@/tinyMCE/stoichiometry/table/StoichiometryTableGrid")>(
    "@/tinyMCE/stoichiometry/table/StoichiometryTableGrid",
  );
  return {
    default: (props: React.ComponentProps<typeof actual.default>) => {
      stoichiometryTableGridSpy(props);
      if (useWrapperStubs.current) {
        // biome-ignore lint/a11y/useSemanticElements: test stub mirrors MUI DataGrid ARIA markup
        return <div role="grid" aria-label="Stoichiometry table grid" />;
      }
      return <actual.default {...props} />;
    },
  };
});

vi.mock("@/tinyMCE/stoichiometry/table/StaticStoichiometryTable", async () => {
  const actual = await vi.importActual<typeof import("@/tinyMCE/stoichiometry/table/StaticStoichiometryTable")>(
    "@/tinyMCE/stoichiometry/table/StaticStoichiometryTable",
  );
  return {
    default: (props: React.ComponentProps<typeof actual.default>) => {
      staticStoichiometryTableSpy(props);
      if (useWrapperStubs.current) {
        return <div>{"Static stoichiometry table"}</div>;
      }
      return <actual.default {...props} />;
    },
  };
});

vi.mock("@/tinyMCE/stoichiometry/StoichiometryTableLoadingDialog", async () => {
  const actual = await vi.importActual<typeof import("@/tinyMCE/stoichiometry/StoichiometryTableLoadingDialog")>(
    "@/tinyMCE/stoichiometry/StoichiometryTableLoadingDialog",
  );
  return {
    default: () =>
      useWrapperStubs.current ? (
        <div role="dialog" aria-label="common:stoichiometry.dialog.loadingMoleculeInformation">
          {"common:stoichiometry.dialog.loadingMoleculeInformation"}
        </div>
      ) : (
        <actual.default />
      ),
  };
});

function makeMolecule(): EditableMolecule {
  return {
    id: 1,
    rsChemElement: null,
    inventoryLink: null,
    savedInventoryLink: null,
    deletedInventoryLink: null,
    role: "REACTANT",
    formula: null,
    name: "Cyclopentane",
    smiles: "C1CCCCC1",
    coefficient: 1,
    molecularWeight: 84.16,
    mass: 5,
    moles: null,
    actualAmount: 5,
    actualMoles: null,
    actualYield: null,
    limitingReagent: false,
    notes: null,
  };
}

/*
 * Mirrors the molecule data the Playwright spec served from
 * `/api/v1/stoichiometry`. The story queries the latest revision for
 * stoichiometryId 1.
 */
function createMockStoichiometryResponse() {
  return {
    id: 3,
    revision: 1,
    parentReaction: {
      id: 32769,
      parentId: 226,
      ecatChemFileId: null,
      dataImage: "mock-image-data",
      chemElements: "mock-chem-elements",
      smilesString: "C1=CC=CC=C1.C1C=CC=C1>>C1CCCCC1",
      chemId: null,
      reactionId: null,
      rgroupId: null,
      metadata: "{}",
      chemElementsFormat: "KET",
      creationDate: 1753964538000,
      imageFileProperty: {},
    },
    molecules: [
      {
        id: 4,
        rsChemElement: null,
        role: "REACTANT",
        formula: "C6 H6",
        name: "Benzene",
        smiles: "C1=CC=CC=C1",
        inventoryLink: null,
        coefficient: 1.0,
        molecularWeight: 1.0,
        mass: 10.0,
        actualAmount: 2.0,
        actualYield: 2.0,
        limitingReagent: true,
        notes: null,
      },
      {
        id: 5,
        rsChemElement: null,
        role: "REACTANT",
        formula: "C5 H6",
        name: "Cyclopentadiene",
        smiles: "C1C=CC=C1",
        inventoryLink: {
          id: 501,
          inventoryItemGlobalId: "SS123",
          stockDeducted: false,
        },
        coefficient: 2.0,
        molecularWeight: 1.0,
        mass: 10.0,
        actualAmount: 5.0,
        actualYield: 5.0,
        limitingReagent: false,
        notes: null,
      },
      {
        id: 6,
        rsChemElement: null,
        role: "PRODUCT",
        formula: "C6 H12",
        name: "Cyclopentane",
        smiles: "C1CCCCC1",
        inventoryLink: {
          id: 502,
          inventoryItemGlobalId: "SS124",
          stockDeducted: false,
        },
        coefficient: 3.0,
        molecularWeight: 1.0,
        mass: 10.0,
        actualAmount: 5.0,
        actualYield: 5.0,
        limitingReagent: false,
        notes: null,
      },
      {
        id: 7,
        rsChemElement: null,
        role: "AGENT",
        formula: "C2 H6 O",
        name: "Ethanol",
        smiles: "CCO",
        inventoryLink: {
          id: 503,
          inventoryItemGlobalId: "SS125",
          stockDeducted: false,
        },
        coefficient: 1.0,
        molecularWeight: 46.07,
        mass: 5.0,
        actualAmount: 5.0,
        actualYield: null,
        limitingReagent: false,
        notes: null,
      },
    ],
  };
}

const subSampleResponses: Record<number, unknown> = {
  123: { id: 123, globalId: "SS123", quantity: { numericValue: 4, unitId: 7 } },
  124: { id: 124, globalId: "SS124", quantity: { numericValue: 10, unitId: 7 } },
  125: { id: 125, globalId: "SS125", quantity: { numericValue: 25, unitId: 3 } },
};

function oauthToken() {
  const payload = {
    iss: "http://localhost:8080",
    iat: Date.now(),
    exp: Math.floor(Date.now() / 1000) + 300,
    refreshTokenHash: "fe15fa3d5e3d5a47e33e9e34229b1ea2314ad6e6f13fa42addca4f1439582a4d",
  };
  return Jwt.sign(payload, "dummySecretKey");
}

function routeNetwork() {
  server.use(
    http.get("/userform/ajax/inventoryOauthToken", () => HttpResponse.json({ data: oauthToken() })),
    http.get("/api/v1/stoichiometry", () => HttpResponse.json(createMockStoichiometryResponse())),
    http.post("/api/v1/stoichiometry/molecule/info", () =>
      HttpResponse.json({ molecularWeight: 46.07, formula: "C2 H6 O" }),
    ),
    http.get("/api/inventory/v1/subSamples/:id", ({ params }) => {
      const body = subSampleResponses[Number(params.id)];
      return body
        ? HttpResponse.json(body)
        : HttpResponse.json({ message: "Not Found" }, { status: 404, statusText: "Not Found" });
    }),
  );
}

/**
 * Waits for the data story's React Query suspense + molecule-info bootstrap to
 * settle and the grid to appear.
 */
async function renderLoadedTable() {
  const view = render(<StoichiometryTableWithDataStory />);
  const grid = await screen.findByRole("grid", undefined, { timeout: 10000 });
  await waitFor(() => {
    expect(screen.queryByText("common:stoichiometry.dialog.loadingMoleculeInformation")).not.toBeInTheDocument();
  });
  return { ...view, grid };
}

describe("StoichiometryTable", () => {
  beforeEach(() => {
    vi.clearAllMocks();
    useWrapperStubs.current = false;
    mockAxios.reset();
    mockAxios.onGet("/api/v1/userDetails/uiNavigationData").reply(200, uiNavigationData());
    mockAxios.onGet("/session/ajax/livechatProperties").reply(200, { livechatEnabled: false });
    mockAxios.onAny().reply(200, {});
  });

  describe("wrapper rendering", () => {
    beforeEach(() => {
      useWrapperStubs.current = true;
    });

    it("renders a loading dialog while editable molecule info is being fetched", () => {
      const controller: StoichiometryTableController = {
        allMolecules: [makeMolecule()],
        linkedInventoryQuantityInfoByGlobalId: new Map(),
        isGettingMoleculeInfo: true,
        addReagent: vi.fn(() => Promise.resolve()),
        deleteReagent: vi.fn(),
        updateInventoryStock: vi.fn(() => Promise.resolve({ results: [] })),
        pickInventoryLink: vi.fn(),
        removeInventoryLink: vi.fn(),
        undoRemoveInventoryLink: vi.fn(),
        selectLimitingReagent: vi.fn(),
        processRowUpdate: vi.fn((newRow: EditableMolecule) => newRow),
      };

      render(
        <StoichiometryTableControllerProvider value={controller}>
          <StoichiometryTable editable stoichiometryId={3} stoichiometryRevision={1} activeChemId={123} />
        </StoichiometryTableControllerProvider>,
      );

      expect(
        screen.getByRole("dialog", { name: "common:stoichiometry.dialog.loadingMoleculeInformation" }),
      ).toBeVisible();
      expect(stoichiometryTableGridSpy).not.toHaveBeenCalled();
    });

    it("delegates read-only rendering to StaticStoichiometryTable", () => {
      render(<StoichiometryTable stoichiometryId={3} stoichiometryRevision={1} />);

      expect(screen.getByText("Static stoichiometry table")).toBeVisible();
      expect(staticStoichiometryTableSpy).toHaveBeenCalledWith(
        expect.objectContaining({
          stoichiometryId: 3,
          stoichiometryRevision: 1,
          editable: false,
        }),
      );
    });
  });

  describe("editable table rendered with data", () => {
    beforeEach(() => {
      // Render the real component tree against the data-grid stub rather than
      // the simplified wrapper stubs. The outer beforeEach already resets this,
      // but set it explicitly so the intent survives any future reordering or
      // file-level test concurrency.
      useWrapperStubs.current = false;
      routeNetwork();
    });

    describe("in English", () => {
      // Check the real copy: in cimode the Delete button's aria-label and visible text are different keys,
      // so axe's label-content-name-mismatch rule could never pass.
      setupRealAppI18n();

      it("has no accessibility violations", async () => {
        const { baseElement } = await renderLoadedTable();

        await expectAccessible(baseElement);
      });
    });

    it("keeps Update Inventory Stock disabled until inventory quantities load", async () => {
      let releaseSubSampleResponses: () => void = () => {};
      const subSampleGate = new Promise<void>((resolve) => {
        releaseSubSampleResponses = resolve;
      });
      server.use(
        http.get("/api/inventory/v1/subSamples/:id", async ({ params }) => {
          await subSampleGate;
          const body = subSampleResponses[Number(params.id)];
          return body
            ? HttpResponse.json(body)
            : HttpResponse.json({ message: "Not Found" }, { status: 404, statusText: "Not Found" });
        }),
      );

      await renderLoadedTable();

      const button = screen.getByRole("button", { name: "common:stoichiometry.inventoryUpdate.updateInventoryStock" });
      expect(button).toBeDisabled();

      releaseSubSampleResponses();

      await waitFor(() => {
        expect(button).toBeEnabled();
      });
    });
  });
});
