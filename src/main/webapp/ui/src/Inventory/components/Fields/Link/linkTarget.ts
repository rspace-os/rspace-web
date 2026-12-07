import type { GalleryFile } from "@/eln/gallery/useGalleryListing";
import i18n from "@/modules/common/i18n";
import type { FilestoreLinkTarget } from "@/stores/definitions/ExtraField";

/**
 * Shared client-side validation for link targets, used by both the extra-field
 * link editor (UpdateField) and the template-field link editor (LinkFieldValue).
 * Mirrors the backend's InventoryLinkValidator: syntactic Global ID parse, a
 * supported target prefix, and no self-links. Existence checks require a server
 * round-trip and live in checkLinkTargetExists.
 */

// Inventory items (SA/SS/IC/IN, plus IT sample templates and NT instrument templates)
// and ELN documents (SD), notebooks (NB) and gallery files (GL).
export const ALLOWED_TARGET_PREFIXES: ReadonlySet<string> = new Set([
  "SA",
  "SS",
  "IC",
  "IN",
  "IT",
  "NT",
  "SD",
  "NB",
  "GL",
]);

export const GLOBAL_ID_PATTERN = /^([A-Z]{2})(\d+)(?:v(\d+))?$/;

/**
 * Inventory Global-ID prefix -> REST API path segment, shared so the map cannot
 * drift between the existence check, the info/version dialogs and the
 * back-reference panels (IT was missing from some copies before).
 */
export const INVENTORY_PREFIX_TO_API_PATH: Record<string, string> = {
  SA: "samples",
  SS: "subSamples",
  IC: "containers",
  IN: "instruments",
  IT: "sampleTemplates",
  NT: "instrumentTemplates",
};

/** True when target points at the same item as source, ignoring any version suffix. */
export function isSelfLink(sourceGlobalId: string, targetGlobalId: string): boolean {
  const source = GLOBAL_ID_PATTERN.exec(sourceGlobalId);
  const target = GLOBAL_ID_PATTERN.exec(targetGlobalId);
  return Boolean(source && target && source[1] === target[1] && source[2] === target[2]);
}

/** Validates only the target Global ID; relation-type validity is reported on its own field. */
export function validateTarget(targetGlobalId: string, sourceGlobalId: string): { ok: boolean; reason: string } {
  const parsed = GLOBAL_ID_PATTERN.exec(targetGlobalId);
  if (!parsed) return { ok: false, reason: i18n.t("inventory:fields.link.targetValidation.required") };
  if (!ALLOWED_TARGET_PREFIXES.has(parsed[1]))
    return {
      ok: false,
      reason: i18n.t("inventory:fields.link.targetValidation.supportedType"),
    };
  if (parsed[3] !== undefined)
    // versions are pinned through the version dialog, never typed: the dialog
    // only offers versions the target actually has, and pinning also captures
    // the matching audit revision
    return {
      ok: false,
      reason: i18n.t("inventory:fields.link.targetValidation.noVersionSuffix"),
    };
  if (isSelfLink(sourceGlobalId, targetGlobalId))
    return { ok: false, reason: i18n.t("inventory:fields.link.targetValidation.selfLink") };
  return { ok: true, reason: "" };
}

// Blank as the server's StringUtils.isBlank reads it, through Java's Character.isWhitespace, which
// differs from String.prototype.trim: no-break spaces and U+FEFF are not blank, U+001C-U+001F are.
// biome-ignore lint/suspicious/noControlCharactersInRegex: Java's whitespace set includes these control characters
const JAVA_BLANK = /^[\t-\r\u001c-\u0020\u1680\u2000-\u2006\u2008-\u200a\u2028\u2029\u205f\u3000]*$/;

/**
 * The link target for a file or folder picked inside a filestore, or null for anything else (the
 * filestore itself or its root, an item of another Gallery section). The path is given in the form
 * the server stores, so a re-picked item compares equal to the saved link, and the target carries
 * the item's own id where the filestore gives one.
 */
export function filestoreTargetOf(file: GalleryFile): { target: FilestoreLinkTarget; filestoreName: string } | null {
  // tested by property, not by class, to keep the Gallery listing module out of the Inventory bundle
  const filestore = file.path[0];
  if (!("remotePath" in file) || typeof file.remotePath !== "string" || typeof filestore?.id !== "number") return null;
  const relativePath = file.remotePath.replace(/^\/+|\/+$/g, "");
  // the server's rule: a blank path is the filestore's root, and a "." or ".." segment resolves to nothing
  if (JAVA_BLANK.test(relativePath) || relativePath.split("/").some((s) => s === "." || s === "..")) return null;
  const target: FilestoreLinkTarget = { filestoreId: filestore.id, remotePath: `/${relativePath}` };
  if ("nfsId" in file && typeof file.nfsId === "number") target.nfsId = file.nfsId;
  return { target, filestoreName: filestore.name };
}

/**
 * Same filestore, path and id, an absent id counting as null. Stricter than the server, which keeps
 * a stored id when the payload has none.
 */
export function isSameFilestoreTarget(
  a: FilestoreLinkTarget | null | undefined,
  b: FilestoreLinkTarget | null | undefined,
): boolean {
  return (
    (a?.filestoreId ?? null) === (b?.filestoreId ?? null) &&
    (a?.remotePath ?? null) === (b?.remotePath ?? null) &&
    (a?.nfsId ?? null) === (b?.nfsId ?? null)
  );
}
