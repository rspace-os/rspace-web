import "@/__tests__/__mocks__/matchMedia";
import { render, screen } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { describe, expect, it, vi } from "vitest";
import type { GalleryFile } from "@/eln/gallery/useGalleryListing";
import Result from "@/util/result";

vi.mock("@/eln/gallery/components/Sidebar", () => ({
  default: ({ selectedSection, onlySection }: { selectedSection: string; onlySection?: string }) => (
    <div data-testid="sidebar" data-section={selectedSection} data-only-section={onlySection ?? "none"} />
  ),
}));
vi.mock("@/eln/gallery/components/MainPanel", async () => {
  const { useGallerySelection } = await import("@/eln/gallery/useGallerySelection");
  return {
    default: function MainPanel() {
      const selection = useGallerySelection();
      return (
        <button
          type="button"
          aria-label="select a file"
          onClick={() => selection.append({ key: "GL1", id: 1 } as unknown as GalleryFile)}
        />
      );
    },
  };
});
vi.mock("@/components/AppBar", () => ({ default: () => null }));
vi.mock("@/hooks/api/useUiPreference", async (importOriginal) => ({
  ...(await importOriginal<typeof import("@/hooks/api/useUiPreference")>()),
  default: (_key: string, { defaultValue }: { defaultValue: unknown }) => [defaultValue, () => {}],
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

  it("does not submit a file selected before the picker was closed and reopened", async () => {
    const user = userEvent.setup();
    const onSubmit = vi.fn();
    const picker = (open: boolean) => (
      <GalleryPicker open={open} onClose={() => {}} onSubmit={onSubmit} validateSelection={() => Result.Ok(null)} />
    );
    const { rerender } = render(picker(true));
    await user.click(screen.getByRole("button", { name: "select a file" }));

    rerender(picker(false));
    rerender(picker(true));
    await user.click(screen.getByRole("button", { name: /actions\.add/ }));

    expect(onSubmit).not.toHaveBeenCalled();
  });
});
