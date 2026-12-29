import { act, type ReactNode, useEffect } from "react";
import { afterEach, describe, expect, test, vi } from "vitest";

const unmounted = vi.fn();

vi.mock("@/stores/stores/getRootStore", () => ({
  default: () => ({ materialsStore: { resetDocumentListCache: () => {} } }),
}));
vi.mock("@/Inventory/Analytics", () => ({ default: ({ children }: { children: ReactNode }) => children }));
vi.mock("@/modules/common/i18n/I18nRoot", () => ({ default: ({ children }: { children: ReactNode }) => children }));
vi.mock("../MaterialsListing", () => ({
  FAB_SIZE: 40,
  MaterialsListing: ({ elnFieldId }: { elnFieldId: string }) => {
    useEffect(() => () => unmounted(elnFieldId), [elnFieldId]);
    return null;
  },
  NewMaterialsListing: () => null,
}));

function addEntry(fieldId: string) {
  const content = document.createElement("div");
  content.innerHTML = `<div class="invMaterialsListing" data-field-id="${fieldId}" data-document-id="5"></div>`;
  document.body.append(content);
  return content;
}

afterEach(() => {
  document.body.innerHTML = "";
});

describe("MaterialsListingEntrypoint", () => {
  test("unmounts the previous notebook entry's widgets when the next entry is shown", async () => {
    const firstEntry = addEntry("11");
    await act(async () => {
      await import("../MaterialsListingEntrypoint");
    });

    // journal.js replaces the entry's HTML, then fires listOfMaterialInit
    firstEntry.remove();
    addEntry("21");
    act(() => {
      window.dispatchEvent(new CustomEvent("listOfMaterialInit"));
    });

    expect(unmounted).toHaveBeenCalledTimes(1);
    expect(unmounted).toHaveBeenCalledWith("11");
  });
});
