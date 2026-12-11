import { renderHook, waitFor } from "@testing-library/react";
import { HttpResponse, http } from "msw";
import { beforeEach, describe, expect, test } from "vitest";
import { server } from "@/__tests__/mswServer";
import {
  deploymentPropertyQueryClient,
  deploymentPropertyQueryKeys,
  wopiSupportedExtsQueryKeys,
} from "@/hooks/api/deploymentPropertyQueryClient";
import { galleryFile } from "../components/VersionHistoryDialog.story";
import { HistoricalGalleryFile } from "../historicalGalleryFile";
import usePrimaryAction from "../primaryActionHooks";
import type { GalleryFile } from "../useGalleryListing";

/*
 * The primary action is the second way to reach an editor, alongside the Actions menu. It is
 * reached by double-clicking a tile, by the InfoPanel's action button, and from the tree and
 * carousel views, so a refusal that only the menu honours is not a refusal at all.
 *
 * Both integrations' supported extensions are seeded in the shared query client rather than
 * mocked over the network.
 */

beforeEach(() => {
  for (const [name, value] of [
    ["collabora.wopi.enabled", true],
    ["msoffice.wopi.enabled", true],
    ["snapgene.available", "ALLOWED"],
  ] as const) {
    deploymentPropertyQueryClient.setQueryData(deploymentPropertyQueryKeys.property(name), value);
  }
  deploymentPropertyQueryClient.setQueryData(wopiSupportedExtsQueryKeys.collabora, new Set(["docx"]));
  deploymentPropertyQueryClient.setQueryData(wopiSupportedExtsQueryKeys.officeOnline, new Set<string>());
});

const primaryActionFor = (file: GalleryFile) => renderHook(() => usePrimaryAction()).result.current(file);

const docx = (overrides: Partial<GalleryFile> = {}) =>
  galleryFile({ name: "protocol.docx", extension: "docx", ...overrides });

const dna = (overrides: Partial<GalleryFile> = {}) =>
  galleryFile({ name: "plasmid.dna", extension: "dna", ...overrides });

const pinnedVersionOf = (file: GalleryFile) =>
  new HistoricalGalleryFile({
    file,
    version: 1,
    size: 918,
    modificationDate: new Date("2026-06-11T09:30:00Z"),
    name: file.name,
    description: null,
  });

describe("usePrimaryAction", () => {
  test("offers Collabora editing for a live document", () => {
    // the control: without this the pinned assertion below could pass for the wrong reason
    const action = primaryActionFor(docx());

    expect(action.orElseGet(() => ({ tag: "none" }))).toEqual({
      tag: "collabora",
      url: "/collaboraOnline/GL42/edit",
    });
  });

  test("refuses to edit a past version, which would edit the live document", () => {
    /*
     * HistoricalGalleryFile delegates globalId unversioned by design, so the Collabora URL it
     * would produce points at the live document. Editing from a page labelled "locked for
     * editing" would silently modify current content.
     */
    const action = primaryActionFor(pinnedVersionOf(docx()));

    expect(action.isError).toBe(true);
  });

  test("offers a SnapGene preview for a live DNA file", () => {
    const action = primaryActionFor(dna());

    expect(action.orElseGet(() => ({ tag: "none" })).tag).toBe("snapgene");
  });

  test("refuses to preview a past version, which would show live content", () => {
    /*
     * /molbiol/dna/png takes a bare id with no version, so the preview would render today's
     * sequence beneath a "version 1" badge. No preview is better than the wrong one.
     */
    const action = primaryActionFor(pinnedVersionOf(dna()));

    expect(action.isError).toBe(true);
  });
});

describe("usePrimaryAction with a cold extension cache", () => {
  /*
   * Each editor's extensions are fetched only when its own deployment flag is on, so swapping the
   * flags would hide the enabled editor and fetch the disabled one's extensions.
   */
  test.each([
    { enabledFlag: "collabora.wopi.enabled", tag: "collabora", url: "/collaboraOnline/GL42/edit" },
    { enabledFlag: "msoffice.wopi.enabled", tag: "officeonline", url: "/officeOnline/GL42/view" },
  ] as const)("$enabledFlag alone fetches only its editor's extensions", async ({ enabledFlag, tag, url }) => {
    for (const name of ["collabora.wopi.enabled", "msoffice.wopi.enabled"]) {
      deploymentPropertyQueryClient.setQueryData(deploymentPropertyQueryKeys.property(name), name === enabledFlag);
    }
    deploymentPropertyQueryClient.setQueryData(deploymentPropertyQueryKeys.property("aspose.enabled"), false);
    deploymentPropertyQueryClient.removeQueries({ queryKey: wopiSupportedExtsQueryKeys.collabora });
    deploymentPropertyQueryClient.removeQueries({ queryKey: wopiSupportedExtsQueryKeys.officeOnline });
    const calls = { collabora: 0, officeonline: 0 };
    server.use(
      http.get("/collaboraOnline/supportedExts", () => {
        calls.collabora++;
        return HttpResponse.json({ docx: {} });
      }),
      http.get("/officeOnline/supportedExts", () => {
        calls.officeonline++;
        return HttpResponse.json({ docx: {} });
      }),
    );

    const { result } = renderHook(() => usePrimaryAction());

    await waitFor(() => expect(result.current(docx()).orElseGet(() => ({ tag: "none" }))).toEqual({ tag, url }));
    expect(calls).toEqual({ collabora: tag === "collabora" ? 1 : 0, officeonline: tag === "officeonline" ? 1 : 0 });
  });
});
