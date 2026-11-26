import { ThemeProvider } from "@mui/material/styles";
import { act, render, screen } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { observable, runInAction } from "mobx";
import { describe, expect, test, vi } from "vitest";
import type { IdentifierField } from "../../../../../stores/definitions/Identifier";
import type { InventoryRecord } from "../../../../../stores/definitions/InventoryRecord";
import materialTheme from "../../../../../theme";
import MultipleInputHandler from "../MultipleInputHandler";
import "@/__tests__/__mocks__/matchMedia";

const mockActiveResult = {
  updateIdentifiers: vi.fn(),
} as unknown as InventoryRecord;

const Wrapper = ({ children }: { children: React.ReactNode }) => (
  <ThemeProvider theme={materialTheme}>{children}</ThemeProvider>
);

const datesField = (dateValue: Date): IdentifierField => ({
  key: "Dates",
  value: [{ value: dateValue, type: "CREATED" }],
  options: [{ value: "CREATED", label: "inventory:identifierModel.dateTypes.created" }],
  selectLabelLabel: "inventory:fields.identifiers.dates.typeLabel",
  handler: vi.fn(),
});

describe("MultipleInputHandler — Dates field", () => {
  test("a Date value in editable mode does not show the Invalid Date error", () => {
    const { container } = render(
      <MultipleInputHandler field={datesField(new Date(2027, 4, 25))} activeResult={mockActiveResult} editable />,
      { wrapper: Wrapper },
    );
    expect(container).not.toMatchTextContent("common:inputs.dateField.invalidDate");
  });

  test("in read-only mode a Date value is displayed as a yyyy-MM-dd string", () => {
    render(
      <MultipleInputHandler
        field={datesField(new Date(2027, 4, 25))}
        activeResult={mockActiveResult}
        editable={false}
      />,
      { wrapper: Wrapper },
    );
    expect(screen.getByText("2027-05-25")).toBeInTheDocument();
  });
});

describe("MultipleInputHandler rows", () => {
  test("a date's open picker stays open when an earlier date is removed", async () => {
    const user = userEvent.setup();
    const field = observable<IdentifierField>(
      {
        ...datesField(new Date(2027, 4, 25)),
        value: [
          { value: new Date(2027, 4, 25), type: "CREATED" },
          { value: new Date(2027, 5, 26), type: "CREATED" },
        ],
      },
      { handler: false },
    );
    render(<MultipleInputHandler field={field} activeResult={mockActiveResult} editable />, { wrapper: Wrapper });
    const [, secondPickerButton] = screen.getAllByRole("button", { name: /choose date/i });
    await user.click(secondPickerButton);
    expect(await screen.findByRole("dialog")).toBeInTheDocument();

    act(() => {
      runInAction(() => {
        (field.value as Array<unknown>).splice(0, 1);
      });
    });

    expect(screen.getByRole("dialog")).toBeInTheDocument();
  });
});
