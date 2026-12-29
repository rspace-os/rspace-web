import { act, screen, waitFor, within } from "@testing-library/react";
import { afterEach, beforeAll, beforeEach, describe, expect, it, type MockInstance, vi } from "vitest";

vi.mock("../ChemCard", () => ({
  default: ({ item }: { item: { id: string } }) => <section aria-label={`Chemical ${item.id}`}>{item.id}</section>,
}));

const SIDEBAR_EVENTS = ["tinymce-chem-inserted", "tinymce-chem-updated", "tinymce-chem-sidebar"] as const;

let addListener: MockInstance<typeof document.addEventListener>;
let removeListener: MockInstance<typeof document.removeEventListener>;

function mountEditor(fieldId: number): { editor: HTMLDivElement; sidebar: HTMLDivElement } {
  const editor = document.createElement("div");
  editor.className = "tox-tinymce";
  const iframe = document.createElement("iframe");
  iframe.id = `field_${fieldId}_ifr`;
  const sidebar = document.createElement("div");
  sidebar.className = "tox-sidebar__pane-container";
  editor.append(iframe, sidebar);
  document.body.appendChild(editor);

  const iframeDocument = iframe.contentDocument;
  if (!iframeDocument) throw new Error("iframe has no document");
  const chemicalImage = iframeDocument.createElement("img");
  chemicalImage.id = "chem-1";
  chemicalImage.className = "chem";
  iframeDocument.body.appendChild(chemicalImage);

  return { editor, sidebar };
}

function dispatch(type: string, detail: unknown) {
  return act(async () => {
    document.dispatchEvent(new CustomEvent(type, { detail }));
  });
}

function removeEditor(editor: HTMLElement) {
  return act(async () => {
    editor.remove();
  });
}

describe("SidebarInfoEntrypoint", () => {
  beforeAll(async () => {
    await import("../SidebarInfoEntrypoint");
  });

  beforeEach(() => {
    addListener = vi.spyOn(document, "addEventListener");
    removeListener = vi.spyOn(document, "removeEventListener");
  });

  afterEach(async () => {
    vi.restoreAllMocks();
    await act(async () => {
      document.querySelectorAll(".tox-tinymce").forEach((editor) => {
        editor.remove();
      });
    });
  });

  it("removes the sidebar's document listeners when its editor is removed", async () => {
    const { editor } = mountEditor(1);
    await dispatch("tinymce-iframe-loaded", "#field_1_ifr");

    const registered = SIDEBAR_EVENTS.map((type) => {
      const call = addListener.mock.calls.find(([calledType]) => calledType === type);
      if (!call) throw new Error(`no ${type} listener registered`);
      return [type, call[1]] as const;
    });

    await removeEditor(editor);

    await waitFor(() => {
      for (const [type, handler] of registered) {
        expect(removeListener).toHaveBeenCalledWith(type, handler);
      }
    });
  });

  it("shows a chemical card in the sidebar after the same field is edited again", async () => {
    const first = mountEditor(1);
    await dispatch("tinymce-iframe-loaded", "#field_1_ifr");
    await removeEditor(first.editor);

    const { sidebar } = mountEditor(1);
    await dispatch("tinymce-iframe-loaded", "#field_1_ifr");
    await dispatch("tinymce-chem-sidebar", true);
    await dispatch("tinymce-chem-inserted", "chem-1");

    expect(await within(sidebar).findAllByRole("region", { name: "Chemical chem-1" })).toHaveLength(1);
    expect(screen.getAllByRole("region", { name: "Chemical chem-1" })).toHaveLength(1);
    expect(first.sidebar).toBeEmptyDOMElement();
  });
});
