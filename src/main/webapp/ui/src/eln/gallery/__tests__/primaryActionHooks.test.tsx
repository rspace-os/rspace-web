import { renderHook } from "@testing-library/react";
import type React from "react";
import { beforeEach, describe, expect, test } from "vitest";
import { deploymentPropertyQueryClient, deploymentPropertyQueryKeys } from "@/hooks/api/deploymentPropertyQueryClient";
import { galleryFile } from "../components/VersionHistoryDialog.story";
import { HistoricalGalleryFile } from "../historicalGalleryFile";
import usePrimaryAction, { useDocumentPreviewOfGalleryFile } from "../primaryActionHooks";
import { CollaboraContext } from "../useCollabora";
import type { GalleryFile } from "../useGalleryListing";
import { OfficeOnlineContext } from "../useOfficeOnline";

/*
 * The primary action is the second way to reach an editor, alongside the Actions menu. It is
 * reached by double-clicking a tile, by the InfoPanel's action button, and from the tree and
 * carousel views, so a refusal that only the menu honours is not a refusal at all.
 *
 * Both integrations are injected through their contexts rather than mocked over the network:
 * useCollabora and useOfficeOnline read a context first and only fetch when it is empty.
 */
function wrapper({ children }: { children: React.ReactNode }) {
  return (
    <CollaboraContext.Provider value={{ supportedExts: new Set(["docx"]) }}>
      <OfficeOnlineContext.Provider value={{ supportedExts: new Set() }}>{children}</OfficeOnlineContext.Provider>
    </CollaboraContext.Provider>
  );
}

beforeEach(() => {
  for (const [name, value] of [
    ["collabora.wopi.enabled", true],
    ["msoffice.wopi.enabled", true],
    ["snapgene.available", "ALLOWED"],
    ["conversion.enabled", true],
  ] as const) {
    deploymentPropertyQueryClient.setQueryData(deploymentPropertyQueryKeys.property(name), value);
  }
});

const primaryActionFor = (file: GalleryFile) => renderHook(() => usePrimaryAction(), { wrapper }).result.current(file);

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

  test("offers conversion preview for every supported document format", () => {
    const previewDocument = renderHook(() => useDocumentPreviewOfGalleryFile(), { wrapper }).result.current;

    for (const extension of [
      "csv",
      "doc",
      "docx",
      "md",
      "odt",
      "rtf",
      "txt",
      "xls",
      "xlsx",
      "ods",
      "pdf",
      "ppt",
      "pptx",
      "odp",
    ]) {
      const preview = previewDocument(galleryFile({ name: `document.${extension}`, extension }));

      expect(preview.isOk, extension).toBe(true);
    }
  });
});
