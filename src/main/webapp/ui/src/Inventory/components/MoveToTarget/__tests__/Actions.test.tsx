import { ThemeProvider } from "@mui/material/styles";
import { render, screen } from "@testing-library/react";
import { afterEach, describe, expect, test } from "vitest";
import { makeMockRootStore } from "../../../../stores/stores/__tests__/RootStore/mocking";
import { storesContext } from "../../../../stores/stores-context";
import materialTheme from "../../../../theme";
import Actions from "../Actions";

const renderMobileMoveStep = (submitting: "NO" | "TO-OTHER") =>
  render(
    <ThemeProvider theme={materialTheme}>
      <storesContext.Provider
        value={makeMockRootStore({
          moveStore: {
            submitting,
            selectedResults: [],
            activeResult: { selectedLocations: [], cType: "LIST", canStoreRecords: true, canEdit: true },
          },
        })}
      >
        <Actions
          handleClose={() => {}}
          handleMove={() => {}}
          handleBack={() => {}}
          handleNext={() => {}}
          activeStep="right"
        />
      </storesContext.Provider>
    </ThemeProvider>,
  );

describe("Move dialog actions in the single-column layout", () => {
  const originalWidth = window.innerWidth;
  afterEach(() => {
    window.innerWidth = originalWidth;
  });

  test("the Move action is enabled while no move is submitting", () => {
    window.innerWidth = 500;
    renderMobileMoveStep("NO");
    expect(screen.getByRole("button", { name: "common:actions.move" })).toBeEnabled();
  });

  test("the Move action shows it is busy while a move is submitting", () => {
    window.innerWidth = 500;
    renderMobileMoveStep("TO-OTHER");
    expect(screen.getByRole("button", { name: "common:actions.move" })).toBeDisabled();
  });
});
