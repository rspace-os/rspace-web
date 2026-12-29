import { render } from "@testing-library/react";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import Shortcuts from "../Shortcuts";

describe("Shortcuts", () => {
  let setItem: ReturnType<typeof vi.spyOn>;

  beforeEach(() => {
    setItem = vi.spyOn(Storage.prototype, "setItem");
  });

  afterEach(() => {
    setItem.mockRestore();
    localStorage.clear();
  });

  it("removes its document listeners on unmount", () => {
    const { unmount } = render(<Shortcuts />);
    unmount();

    document.dispatchEvent(new Event("shortcuts-submit"));

    expect(setItem).not.toHaveBeenCalled();
  });

  it("removes its document listeners when the dialog closes", () => {
    render(<Shortcuts />);

    document.dispatchEvent(new Event("shortcuts-closed"));
    document.dispatchEvent(new Event("shortcuts-submit"));

    expect(setItem).not.toHaveBeenCalled();
  });

  it("saves once per submit after reopening", () => {
    for (let i = 0; i < 2; i++) {
      render(<Shortcuts />);
      document.dispatchEvent(new Event("shortcuts-closed"));
    }
    render(<Shortcuts />);

    document.dispatchEvent(new Event("shortcuts-submit"));

    expect(setItem).toHaveBeenCalledTimes(2);
  });
});
