import { render } from "@testing-library/react";
import { describe, expect, it } from "vitest";
import Shortcuts from "@/tinyMCE/shortcutsPlugin/Shortcuts";

describe("Shortcuts", () => {
  it("ignores saved shortcuts for actions that no longer exist", () => {
    localStorage.setItem(
      "custom_shortcuts_actions",
      JSON.stringify({ sketch: "control+Shift+9", equation: "control+Shift+7" }),
    );

    render(<Shortcuts />);

    expect(document.getElementById("equation")).toHaveValue("Ctrl+Shift+7");
  });
});
