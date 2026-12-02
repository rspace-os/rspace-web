import type { ExportSelection } from "./common";

// These keys reach t() through a variable, so the i18n extractor cannot see them: keep them in the catalogue.
const WORD_UNAVAILABLE_MESSAGE_KEYS = {
  multiple: "export.format.chooser.wordErrors.multiple",
  folder: "export.format.chooser.wordErrors.folder",
  notebook: "export.format.chooser.wordErrors.notebook",
  allMedia: "export.format.chooser.wordErrors.allMedia",
} as const;

export type WordAvailability =
  | { available: true }
  | {
      available: false;
      // the key, in the workspace namespace, of the message explaining why
      messageKey: (typeof WORD_UNAVAILABLE_MESSAGE_KEYS)[keyof typeof WORD_UNAVAILABLE_MESSAGE_KEYS];
    };

const onlyMedia = (selection: ExportSelection): boolean =>
  selection.type === "selection" && selection.exportTypes.every((n) => n === "MEDIA_FILE");

/**
 * Whether the selection can be exported as PDF. It cannot from the Gallery or
 * a system folder, nor when everything selected is media, as there would be
 * nothing to export in this format (RSPAC-1333).
 */
export function pdfAvailability(selection: ExportSelection): boolean {
  // @ts-expect-error Global variable
  // eslint-disable-next-line @typescript-eslint/no-unsafe-assignment
  const isGallery = typeof isGalleryPage !== "undefined" && isGalleryPage;
  if (isGallery) return false;
  if (selection.type === "selection") return !onlyMedia(selection);
  // @ts-expect-error Global variable
  return typeof isSystemFolderChecked !== "function";
}

/**
 * Whether the selection can be exported as a Word document, which is only
 * possible for a single document that is neither a folder, a notebook, nor
 * media.
 */
export function wordAvailability(selection: ExportSelection): WordAvailability {
  // when several reasons apply, all media takes precedence, then a notebook or folder, then multiple items
  if (onlyMedia(selection)) return { available: false, messageKey: WORD_UNAVAILABLE_MESSAGE_KEYS.allMedia };
  if (selection.type !== "selection" || selection.exportIds.length !== 1)
    return { available: false, messageKey: WORD_UNAVAILABLE_MESSAGE_KEYS.multiple };
  const selectedType = selection.exportTypes[0];
  if (selectedType.includes("FOLDER")) return { available: false, messageKey: WORD_UNAVAILABLE_MESSAGE_KEYS.folder };
  if (selectedType === "NOTEBOOK") return { available: false, messageKey: WORD_UNAVAILABLE_MESSAGE_KEYS.notebook };
  return { available: true };
}
