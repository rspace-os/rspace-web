import { act, screen } from "@testing-library/react";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";

describe("ShortcutsEntrypoint", () => {
  let setItem: ReturnType<typeof vi.spyOn>;

  beforeEach(() => {
    const container = document.createElement("div");
    container.id = "tinymce-shortcuts";
    document.body.appendChild(container);
    setItem = vi.spyOn(Storage.prototype, "setItem");
  });

  afterEach(() => {
    setItem.mockRestore();
    localStorage.clear();
    document.getElementById("tinymce-shortcuts")?.remove();
  });

  it("stays mounted through a persisted pagehide and unmounts on the final one", async () => {
    await import("../ShortcutsEntrypoint");
    document.dispatchEvent(new Event("DOMContentLoaded"));
    await screen.findByRole("tab", { name: /actions/i });

    act(() => {
      window.dispatchEvent(new PageTransitionEvent("pagehide", { persisted: true }));
    });
    document.dispatchEvent(new Event("shortcuts-submit"));
    expect(setItem).toHaveBeenCalledTimes(2);
    expect(screen.getByRole("tab", { name: /actions/i })).toBeInTheDocument();

    setItem.mockClear();
    act(() => {
      window.dispatchEvent(new PageTransitionEvent("pagehide", { persisted: false }));
    });
    document.dispatchEvent(new Event("shortcuts-submit"));
    expect(setItem).not.toHaveBeenCalled();
  });
});
