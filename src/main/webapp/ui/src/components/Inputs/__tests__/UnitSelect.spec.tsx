import { getContrastRatio, ThemeProvider } from "@mui/material/styles";
import { cleanup, render, screen } from "@testing-library/react";
import { afterEach, describe, expect, test, vi } from "vitest";
import { userEvent } from "vitest/browser";
import materialTheme from "@/theme";
import UnitSelect from "../UnitSelect";

vi.mock("@/stores/use-stores", () => ({
  default: () => ({
    unitStore: {
      unitsOfCategory: () => [{ id: 3, label: "ml", category: "volume" }],
    },
  }),
}));

afterEach(() => {
  cleanup();
});

describe("UnitSelect", () => {
  test("shows a focus outline when reached with the keyboard", async () => {
    render(
      <ThemeProvider theme={materialTheme}>
        <input aria-label="Amount" />
        <UnitSelect categories={["volume"]} value={3} handleChange={() => {}} />
      </ThemeProvider>,
    );

    screen.getByRole("textbox", { name: "Amount" }).focus();
    await userEvent.tab();

    const unitSelect = screen.getByRole("combobox", { name: "Quantity units" });
    expect(unitSelect).toHaveFocus();
    const { outlineStyle, outlineWidth, outlineColor } = getComputedStyle(unitSelect);
    expect(outlineStyle).toBe("solid");
    expect(outlineWidth).toBe("2px");
    // WCAG 1.4.11: at least 3:1 against both light and dark surfaces
    expect(getContrastRatio(outlineColor, "rgb(255, 255, 255)")).toBeGreaterThanOrEqual(3);
    expect(getContrastRatio(outlineColor, "rgb(250, 250, 250)")).toBeGreaterThanOrEqual(3);
    expect(getContrastRatio(outlineColor, "rgb(18, 18, 18)")).toBeGreaterThanOrEqual(3);
  });
});
