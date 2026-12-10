import "@/__tests__/__mocks__/matchMedia";
import { render, screen } from "@testing-library/react";
import type React from "react";
import { describe, expect, it, vi } from "vitest";
import Result from "@/util/result";

vi.mock("@/eln/gallery/components/Sidebar", () => ({
  default: ({ selectedSection, onlySection }: { selectedSection: string; onlySection?: string }) => (
    <div data-testid="sidebar" data-section={selectedSection} data-only-section={onlySection ?? "none"} />
  ),
}));
vi.mock("@/eln/gallery/components/MainPanel", () => ({ default: () => null }));
vi.mock("@/components/AppBar", () => ({ default: () => null }));
vi.mock("@/hooks/api/useUiPreference", async (importOriginal) => ({
  ...(await importOriginal<typeof import("@/hooks/api/useUiPreference")>()),
  default: (_key: string, { defaultValue }: { defaultValue: unknown }) => [defaultValue, () => {}],
  UiPreferences: ({ children }: { children: React.ReactNode }) => children,
}));
const { useGalleryListing } = vi.hoisted(() => ({
  useGalleryListing: vi.fn((_args: { withoutCreateMenu?: boolean }) => ({
    galleryListing: { tag: "loading" },
    folderId: { tag: "loading" },
    refreshListing: () => Promise.resolve(),
  })),
}));
vi.mock("@/eln/gallery/useGalleryListing", async (importOriginal) => ({
  ...(await importOriginal<typeof import("@/eln/gallery/useGalleryListing")>()),
  useGalleryListing,
}));

import GalleryPicker from "..";

describe("Gallery picker", () => {
  it.each([
    ["limits its sidebar to the caller's one section", "NetworkFiles" as const, "NetworkFiles", "NetworkFiles", true],
    ["keeps the full sidebar on the remembered section by default", undefined, "Chemistry", "none", false],
  ])("%s", (_label, onlySection, section, only, withoutCreateMenu) => {
    render(
      <GalleryPicker
        open
        onClose={() => {}}
        onSubmit={() => {}}
        validateSelection={() => Result.Ok(null)}
        onlySection={onlySection}
      />,
    );

    const sidebar = screen.getByTestId("sidebar");
    expect(sidebar).toHaveAttribute("data-section", section);
    expect(sidebar).toHaveAttribute("data-only-section", only);
    expect(useGalleryListing).toHaveBeenLastCalledWith(expect.objectContaining({ withoutCreateMenu }));
  });
});
