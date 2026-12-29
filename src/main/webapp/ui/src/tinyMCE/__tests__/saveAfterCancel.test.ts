import { beforeAll, describe, expect, it, vi } from "vitest";
import {
  bootstrapLegacyEditorHarness,
  createJQueryRequestChain,
  type LegacyEditorHarness,
  loadLegacyEditorScript,
} from "./legacyEditorTestHarness";

type DocumentEditWindow = Window &
  typeof globalThis & {
    editSessionExpired: boolean;
    saveInProgress: boolean;
    autosaveInProgressPromise: JQuery.Promise<unknown> | undefined;
    saveStructuredDocument: (close: boolean, unlock: boolean) => void;
    cancelAutosavedEdits: () => void;
  };

const CANCEL_URL = "/workspace/editor/structuredDocument/ajax/cancelAutosavedEdits";

describe("Save waiting for autosaves from an ended session", () => {
  let harness: LegacyEditorHarness;
  const win = window as DocumentEditWindow;

  beforeAll(() => {
    harness = bootstrapLegacyEditorHarness();
    Object.assign(window, {
      editable: "EDIT_MODE",
      recordId: 7,
      currentUser: "user1",
      createURL: (url: string) => url,
      canBeEditable: () => false,
      renameDocumentBeforeSaving: () => harness.$.Deferred().resolve().promise(),
      // confirms the Cancel prompt straight away
      apprise: (_message: string, _options: unknown, onConfirm: () => void) => onConfirm(),
    });
    // documentEdit.js declares top-level consts, so it can only be evaluated once per file.
    loadLegacyEditorScript("documentEdit.js");
  });

  it("does not go on after the user confirms Cancel", async () => {
    const confirmAndNavigateTo = vi.fn();
    Object.assign(harness.RS, { confirmAndNavigateTo });
    // requestEditStatus reacquires the lock through $.ajax
    const ajax = vi.spyOn(harness.$, "ajax").mockImplementation(() => harness.$.Deferred().promise() as JQuery.jqXHR);
    const cancel = createJQueryRequestChain();
    harness.$.post.mockImplementation((url: string, _data: unknown, success: (response: unknown) => void) => {
      expect(url).toBe(CANCEL_URL);
      success({ data: "/workspace/editor/structuredDocument/7" });
      return cancel.chain;
    });
    const lastAutosave = harness.$.Deferred();
    win.editSessionExpired = true;
    win.autosaveInProgressPromise = lastAutosave.promise();

    win.saveStructuredDocument(false, false);
    win.cancelAutosavedEdits();
    cancel.resolve();
    expect(confirmAndNavigateTo).toHaveBeenCalled();
    lastAutosave.reject();

    // jQuery runs then() callbacks asynchronously
    await vi.waitFor(() => expect(win.saveInProgress).toBe(false));
    expect(ajax).not.toHaveBeenCalled();
    expect(harness.$.post).toHaveBeenCalledTimes(1);
  });
});
