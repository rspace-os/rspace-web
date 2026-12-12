import { ThemeProvider } from "@mui/material/styles";
import { render, screen } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import type React from "react";
import { describe, expect, test, vi } from "vitest";
import type { ChemicalFilter } from "../../../../stores/definitions/Search";
import materialTheme from "../../../../theme";
import ChemicalStructureDialog from "../ChemicalStructureDialog";

// the Ketcher editor is exercised end to end; here it only hosts the match type control
vi.mock("../../../../components/Ketcher/KetcherDialog", () => ({
  default: ({ additionalControls }: { additionalControls: React.ReactNode }) => (
    <div role="dialog" aria-label="Structure editor">
      {additionalControls}
    </div>
  ),
}));

const EXACT = "common:ketcher.structureSearch.searchTypeExact";
const SUBSTRUCTURE = "common:ketcher.structureSearch.searchTypeSubstructure";

const dialog = (open: boolean, initialFilter: ChemicalFilter | null) => (
  <ThemeProvider theme={materialTheme}>
    <ChemicalStructureDialog open={open} initialFilter={initialFilter} onSubmit={() => {}} onClose={() => {}} />
  </ThemeProvider>
);

describe("Chemical structure dialog match type", () => {
  test("keeps the user's choice when the parent re-renders with an equal filter", async () => {
    const user = userEvent.setup();
    const { rerender } = render(dialog(true, { chemQuery: "C", chemSearchType: "SUBSTRUCTURE" }));

    await user.click(await screen.findByRole("radio", { name: EXACT }));
    rerender(dialog(true, { chemQuery: "C", chemSearchType: "SUBSTRUCTURE" }));

    expect(screen.getByRole("radio", { name: EXACT })).toBeChecked();
  });

  test("starts from the current filter's match type each time it opens", async () => {
    const user = userEvent.setup();
    const filter: ChemicalFilter = { chemQuery: "C", chemSearchType: "SUBSTRUCTURE" };
    const { rerender } = render(dialog(true, filter));

    await user.click(await screen.findByRole("radio", { name: EXACT }));
    rerender(dialog(false, filter));
    rerender(dialog(true, filter));

    expect(await screen.findByRole("radio", { name: SUBSTRUCTURE })).toBeChecked();
  });
});
