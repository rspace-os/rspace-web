import { ThemeProvider } from "@mui/material/styles";
import { render, screen } from "@testing-library/react";
import { describe, expect, test } from "vitest";
import { makeMockRootStore } from "@/stores/stores/__tests__/RootStore/mocking";
import { storesContext } from "@/stores/stores-context";
import materialTheme from "@/theme";
import FileForImport from "../File";

function renderFilePicker(inventoryReadOnlyReason: string | null) {
  render(
    <ThemeProvider theme={materialTheme}>
      <storesContext.Provider
        value={makeMockRootStore({
          importStore: {
            importData: { byRecordType: () => null },
            isCurrentImportState: () => false,
            fileImportKey: 0,
          },
          peopleStore: { inventoryReadOnlyReason },
        })}
      >
        <FileForImport />
      </storesContext.Provider>
    </ThemeProvider>,
  );
  return screen.getByLabelText(/import\.file\.selectCsvFile/);
}

describe("FileForImport", () => {
  test("a CSV file can be selected", () => {
    expect(renderFilePicker(null)).toBeEnabled();
  });

  test("no CSV file can be selected while Inventory is read-only", () => {
    expect(renderFilePicker("License expired")).toBeDisabled();
  });
});
