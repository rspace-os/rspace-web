import { cleanup, render } from "@testing-library/react";
import { HttpResponse, http } from "msw/http";
import React from "react";
import { afterEach, beforeEach, describe, expect, onTestFinished, test, vi } from "vitest";
import { userEvent } from "vitest/browser";
import { worker } from "@/__tests__/browserMocks";
import { emulateHighContrast, expectNoAxeViolations } from "@/__tests__/pageObjects/accessibility";
import StoichiometryDialogRoot from "../StoichiometryDialogRoot";
import { chemistryIntegrationHandler, createDialogStoichiometryResponse } from "./mocks/stoichiometryMocks";
import { StoichiometryDialogPage } from "./pageObjects/StoichiometryDialogPage";
import {
  StoichiometryDialogWithCalculateButtonStory,
  StoichiometryDialogWithTableStory,
} from "./StoichiometryDialog.story";

type NetworkRequest = { method: string; pathname: string };

const networkRequests: Array<NetworkRequest> = [];

const hasStoichiometryRequest = (method: "POST" | "PUT" | "DELETE"): boolean =>
  networkRequests.some((request) => request.pathname.includes("/api/v1/stoichiometry") && request.method === method);

const dialogStoichiometryHandlers = () => {
  const response = createDialogStoichiometryResponse();
  return [
    http.get("/api/v1/stoichiometry", () => HttpResponse.json(response)),
    http.post("/api/v1/stoichiometry", () => HttpResponse.json(response)),
    http.put("/api/v1/stoichiometry", () => HttpResponse.json(response)),
    http.delete("/api/v1/stoichiometry", () => HttpResponse.json({ success: true })),
  ];
};

const dialog = new StoichiometryDialogPage();

async function expectTableReady() {
  await expect.element(dialog.table).toBeVisible();
  // Cached rows render before the background GET settles. Busy actions stay
  // disabled until it completes, so teardown cannot race that request.
  await expect.element(dialog.deleteButton).toBeEnabled();
}

beforeEach(() => {
  networkRequests.length = 0;
  worker.use(chemistryIntegrationHandler(), ...dialogStoichiometryHandlers());
  worker.events.on("request:start", ({ request }) => {
    networkRequests.push({
      method: request.method,
      pathname: new URL(request.url).pathname,
    });
  });
});

afterEach(() => {
  worker.events.removeAllListeners();
  cleanup();
});

describe("Stoichiometry Dialog", () => {
  test("shows calculate button when no table is present", async () => {
    render(<StoichiometryDialogWithCalculateButtonStory />);
    await expect.element(dialog.calculateButton).toBeVisible();
  });

  test("calculate dialog has no accessibility violations", async () => {
    render(<StoichiometryDialogWithCalculateButtonStory />);
    await expect.element(dialog.calculateButton).toBeVisible();
    await expectNoAxeViolations();
  });

  test("displays stoichiometry table when data is available", async () => {
    render(<StoichiometryDialogWithTableStory />);
    await expectTableReady();
  });

  test("Has no accessibility violations", async () => {
    render(<StoichiometryDialogWithTableStory />);
    await expectTableReady();
    await expectNoAxeViolations();
  });

  test("supports high-contrast mode", async () => {
    await emulateHighContrast();
    render(<StoichiometryDialogWithTableStory />);
    await expectTableReady();
    await expectNoAxeViolations();
  });

  test("invokes callback when table is successfully created", async () => {
    const onTableCreatedSpy = vi.fn();
    render(<StoichiometryDialogWithCalculateButtonStory onTableCreated={onTableCreatedSpy} />);
    await dialog.clickCalculate();
    await expectTableReady();
    expect(onTableCreatedSpy).toHaveBeenCalled();
  });

  test("keeps focus in the dialog when the editor takes it after a table is created", async () => {
    const editorFrame = document.createElement("iframe");
    document.body.append(editorFrame);
    onTestFinished(() => editorFrame.remove());
    const editorBody = editorFrame.contentDocument?.body;
    if (!editorBody) throw new Error("Editor iframe has no body");
    editorBody.contentEditable = "true";
    // TinyMCE focuses its iframe when the new table is written into the document.
    render(<StoichiometryDialogWithCalculateButtonStory onTableCreated={() => editorBody.focus()} />);

    await dialog.calculateWithKeyboard();
    await expectTableReady();
    expect(dialog.dialog.element()).toContainElement(document.activeElement as HTMLElement);

    await userEvent.keyboard("{Escape}");
    await expect.element(dialog.dialog).not.toBeInTheDocument();
  });

  test("makes a POST API call when creating a new table", async () => {
    render(<StoichiometryDialogWithCalculateButtonStory />);
    await dialog.clickCalculate();
    await expectTableReady();
    await expect.poll(() => hasStoichiometryRequest("POST")).toBe(true);
  });

  test("shows an inline error when creating a new table fails", async () => {
    const createErrorMessage = "Unable to create stoichiometry table.";
    worker.use(
      http.post("/api/v1/stoichiometry", () =>
        HttpResponse.json(
          {
            status: "error",
            httpCode: 500,
            internalCode: 500,
            message: createErrorMessage,
            messageCode: null,
            errors: [],
            iso8601Timestamp: "2026-04-07T00:00:00Z",
            data: null,
          },
          { status: 500 },
        ),
      ),
    );

    render(<StoichiometryDialogWithCalculateButtonStory />);
    await dialog.clickCalculate();
    await expect.element(dialog.calculateButton).toBeVisible();
    await expect.element(dialog.inlineError(createErrorMessage)).toBeVisible();
  });

  test("does not show save button when table has not been modified", async () => {
    render(<StoichiometryDialogWithTableStory />);
    await expectTableReady();
    await expect.element(dialog.saveButton).not.toBeInTheDocument();
  });

  test("shows save button when table data is modified by editing a cell", async () => {
    render(<StoichiometryDialogWithTableStory />);
    await expectTableReady();
    await dialog.editFirstMassCell();
    await expect.element(dialog.saveButton).toBeVisible();
  });

  test("shows save button when limiting reagent is changed", async () => {
    render(<StoichiometryDialogWithTableStory />);
    await expectTableReady();
    await dialog.selectLimitingReagent("Cyclopentadiene");
    await expect.element(dialog.saveButton).toBeVisible();
  });

  test("hides save button after saving changes", async () => {
    const onSaveSpy = vi.fn();
    render(<StoichiometryDialogWithTableStory onSave={onSaveSpy} />);
    await expectTableReady();
    await dialog.editFirstMassCell();
    await dialog.saveChanges();
    await expect.poll(() => onSaveSpy.mock.calls.length).toBeGreaterThan(0);
    await expectTableReady();
    await expect.element(dialog.saveButton).not.toBeInTheDocument();
  });

  test("makes a PUT API call when saving changes to the table", async () => {
    const onSaveSpy = vi.fn();
    render(<StoichiometryDialogWithTableStory onSave={onSaveSpy} />);
    await expectTableReady();
    await dialog.editFirstMassCell();
    await dialog.saveChanges();
    await expect.poll(() => onSaveSpy.mock.calls.length).toBeGreaterThan(0);
    await expectTableReady();
    await expect.poll(() => hasStoichiometryRequest("PUT")).toBe(true);
  });

  test("shows delete button when table is present", async () => {
    render(<StoichiometryDialogWithTableStory />);
    await expectTableReady();
    await expect.element(dialog.deleteButton).toBeVisible();
  });

  test("shows confirmation dialog when delete button is clicked", async () => {
    render(<StoichiometryDialogWithTableStory />);
    await expectTableReady();
    await dialog.clickDelete();
    await expect.element(dialog.deleteConfirmationDialog).toBeVisible();
  });

  test("makes a DELETE API call and hides table when deletion is confirmed", async () => {
    // The dialog delegates hiding the table to its parent (it calls onDelete);
    // this stateful wrapper clears the stoichiometry id on delete, mirroring
    // how the document editor drops the table from the page after deletion.
    const DeletableDialog = () => {
      const [stoichiometryId, setStoichiometryId] = React.useState<number | undefined>(1);
      return (
        <StoichiometryDialogRoot
          open
          onClose={() => {}}
          chemId={12345}
          recordId={1}
          stoichiometryId={stoichiometryId}
          stoichiometryRevision={1}
          onDelete={() => setStoichiometryId(undefined)}
        />
      );
    };

    render(<DeletableDialog />);
    await expectTableReady();
    await dialog.clickDelete();
    await dialog.confirmDeletion();
    await expect.poll(() => hasStoichiometryRequest("DELETE")).toBe(true);
    // The grid can disappear during Suspense while deletion is still pending.
    await expect.element(dialog.calculateButton).toBeVisible();
    await expect.element(dialog.table).not.toBeInTheDocument();
  });
});
