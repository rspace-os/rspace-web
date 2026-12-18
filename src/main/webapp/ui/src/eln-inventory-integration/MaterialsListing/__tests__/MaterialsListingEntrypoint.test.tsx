import { act, within } from "@testing-library/react";
import type React from "react";
import { useEffect } from "react";
import { beforeAll, describe, expect, it, vi } from "vitest";

const unmountedFields = vi.hoisted(() => [] as Array<string>);

vi.mock("@/eln-inventory-integration/MaterialsListing/MaterialsListing", () => ({
  FAB_SIZE: 48,
  MaterialsListing: function MaterialsListingStub({ elnFieldId }: { elnFieldId: string }) {
    useEffect(
      () => () => {
        unmountedFields.push(elnFieldId);
      },
      [elnFieldId],
    );
    return <span>{`listing ${elnFieldId}`}</span>;
  },
  NewMaterialsListing: () => null,
}));

vi.mock("@/Inventory/Analytics", () => ({
  default: ({ children }: { children: React.ReactNode }) => <>{children}</>,
}));

vi.mock("@/modules/common/i18n/I18nRoot", () => ({
  default: ({ children }: { children: React.ReactNode }) => <>{children}</>,
}));

// RSDEV-1954 resets the materials store's list cache on each init; keep the real root store out of this test.
vi.mock("@/stores/stores/getRootStore", () => ({
  default: () => ({ materialsStore: { resetDocumentListCache: () => {} } }),
}));

const listing = (fieldId: string) => `<div class="invMaterialsListing" data-field-id="${fieldId}"></div>`;

describe("MaterialsListingEntrypoint", () => {
  beforeAll(async () => {
    document.body.innerHTML = `<div id="journalPage">${listing("1")}</div>`;
    await act(async () => {
      await import("../MaterialsListingEntrypoint");
    });
  });

  it("unmounts the previous entry's listing when the notebook shows another entry", async () => {
    await within(document.body).findByText("listing 1");

    const page = document.getElementById("journalPage");
    if (!page) throw new Error("Expected the notebook page");
    page.innerHTML = listing("2");
    await act(async () => {
      window.dispatchEvent(new Event("listOfMaterialInit"));
    });

    expect(unmountedFields).toEqual(["1"]);
    await within(document.body).findByText("listing 2");
  });
});
