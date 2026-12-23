import { describe, expect, test, vi } from "vitest";
import "@/__tests__/__mocks__/matchMedia";
import { ThemeProvider } from "@mui/material/styles";
import { render, screen, within } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import type React from "react";
import { makeMockInstrumentTemplate } from "../../../../stores/models/__tests__/InstrumentTemplateModel/mocking";
import { makeMockTemplate } from "../../../../stores/models/__tests__/TemplateModel/mocking";
import type { FieldModelAttrs } from "../../../../stores/models/FieldModel";
import type InstrumentTemplateModel from "../../../../stores/models/InstrumentTemplateModel";
import type TemplateModel from "../../../../stores/models/TemplateModel";
import { makeMockRootStore } from "../../../../stores/stores/__tests__/RootStore/mocking";
import { storesContext } from "../../../../stores/stores-context";
import materialTheme from "../../../../theme";
import InstrumentTemplateCustomFields from "../../../InstrumentTemplate/Fields/CustomFields";
import TemplateCustomFields from "../CustomFields";

vi.mock("../../../../common/InvApiService", () => ({ default: {} }));
vi.mock("../../../../stores/stores/getRootStore", () => ({
  default: () => ({
    unitStore: { getUnit: () => ({ label: "ml" }), assertValidUnitId: () => {} },
    trackingStore: { trackEvent: () => {} },
    uiStore: { addAlert: () => {}, setPageNavigationConfirmation: () => {}, setDirty: () => {} },
  }),
}));
vi.mock("../../../../components/Ketcher/KetcherDialog", () => ({
  default: vi.fn(() => <div></div>),
}));

const newField = (name: string): FieldModelAttrs => ({
  name,
  type: "text",
  editing: true,
  initial: true,
  selectedOptions: [],
  columnIndex: null,
  attachment: null,
  mandatory: false,
});

describe("CustomFields", () => {
  test.each([
    [
      "Template",
      TemplateCustomFields,
      (): TemplateModel | InstrumentTemplateModel => makeMockTemplate({ id: null, globalId: null }),
    ],
    [
      "Instrument Template",
      InstrumentTemplateCustomFields,
      (): TemplateModel | InstrumentTemplateModel => makeMockInstrumentTemplate({ id: null, globalId: null }),
    ],
  ] as Array<
    [
      string,
      (props: { onErrorStateChange: () => void }) => React.ReactNode,
      () => TemplateModel | InstrumentTemplateModel,
    ]
  >)("%s: a field keeps its own row when an earlier field is removed", async (_label, Fields, make) => {
    const user = userEvent.setup();
    const template = make();
    template.addField(newField("First"));
    template.addField(newField("Second"));
    template.setEditable(new Set(["fields"]), true);
    render(
      <ThemeProvider theme={materialTheme}>
        <storesContext.Provider
          value={makeMockRootStore({ searchStore: { activeResult: template }, uiStore: { isLarge: true } })}
        >
          <Fields onErrorStateChange={() => {}} />
        </storesContext.Provider>
      </ThemeProvider>,
    );
    const [first, second] = screen.getAllByRole("region");

    await user.click(
      within(first).getByRole("button", { name: "inventory:fields.templateFields.customField.deleteNewField" }),
    );

    // the same element, so the row's component, and any state it holds, moved with its field
    expect(screen.getByRole("region")).toBe(second);
    expect(within(second).getByRole("textbox")).toHaveValue("Second");
  });
});
