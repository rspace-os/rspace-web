import { afterEach, describe, expect, test, vi } from "vitest";
import type { ExportSelection } from "../common";
import { pdfAvailability, wordAvailability } from "../formatAvailability";

const selectionOf = (...exportTypes: Array<"MEDIA_FILE" | "NOTEBOOK" | "NORMAL" | "FOLDER">): ExportSelection => ({
  type: "selection",
  exportTypes,
  exportNames: exportTypes.map((_, i) => `item ${i}`),
  exportIds: exportTypes.map((_, i) => `${i}`),
});

const allOfUsersWork: ExportSelection = { type: "user", username: "user1a", exportIds: [] };

afterEach(() => {
  vi.unstubAllGlobals();
});

describe("pdfAvailability", () => {
  test("A selection that includes a document can be exported as PDF.", () => {
    expect(pdfAvailability(selectionOf("NORMAL", "MEDIA_FILE"))).toBe(true);
  });
  test("A selection of only media cannot be exported as PDF.", () => {
    expect(pdfAvailability(selectionOf("MEDIA_FILE", "MEDIA_FILE"))).toBe(false);
  });
  test("Nothing can be exported as PDF from the Gallery.", () => {
    vi.stubGlobal("isGalleryPage", true);
    expect(pdfAvailability(selectionOf("NORMAL"))).toBe(false);
  });
  test("A user's work can be exported as PDF, except from a system folder.", () => {
    expect(pdfAvailability(allOfUsersWork)).toBe(true);
    vi.stubGlobal("isSystemFolderChecked", () => true);
    expect(pdfAvailability(allOfUsersWork)).toBe(false);
  });
});

describe("wordAvailability", () => {
  test("A single document can be exported as Word.", () => {
    expect(wordAvailability(selectionOf("NORMAL"))).toEqual({ available: true });
  });
  test.each([
    ["several documents", selectionOf("NORMAL", "NORMAL"), "export.format.chooser.wordErrors.multiple"],
    ["a user's work", allOfUsersWork, "export.format.chooser.wordErrors.multiple"],
    ["a folder", selectionOf("FOLDER"), "export.format.chooser.wordErrors.folder"],
    ["a notebook", selectionOf("NOTEBOOK"), "export.format.chooser.wordErrors.notebook"],
    ["a media file", selectionOf("MEDIA_FILE"), "export.format.chooser.wordErrors.allMedia"],
    ["several media files", selectionOf("MEDIA_FILE", "MEDIA_FILE"), "export.format.chooser.wordErrors.allMedia"],
  ])("Exporting %s as Word is unavailable and explained.", (_, selection, messageKey) => {
    expect(wordAvailability(selection)).toEqual({ available: false, messageKey });
  });
});
