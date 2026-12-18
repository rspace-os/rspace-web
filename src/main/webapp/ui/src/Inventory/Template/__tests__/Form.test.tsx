/*
 * @vitest-environment jsdom
 */
import { describe, expect, test, vi } from "vitest";
import "@/__tests__/__mocks__/matchMedia";
import { ThemeProvider } from "@mui/material/styles";
import { render, screen, within } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { HttpResponse, http } from "msw";
import { setupRealAppI18n } from "@/__tests__/helpers/realI18n";
import { server } from "../../../__tests__/mswServer";
import { IsValid } from "../../../components/ValidatingSubmitButton";
import { makeMockTemplate } from "../../../stores/models/__tests__/TemplateModel/mocking";
import { makeMockRootStore } from "../../../stores/stores/__tests__/RootStore/mocking";
import { storesContext } from "../../../stores/stores-context";
import materialTheme from "../../../theme";
import SynchroniseFormSections from "../../components/Stepper/SynchroniseFormSections";
import TemplateForm from "../Form";

vi.mock("../../components/Fields/AccessPermissions", () => ({
  default: vi.fn(() => <div></div>),
}));
vi.mock("../../components/Fields/Image", () => ({
  default: vi.fn(() => <div></div>),
}));
vi.mock("../../../common/InvApiService", () => ({
  default: {
    get: () => ({}),
    query: () => ({}),
  },
}));
vi.mock("../../../stores/stores/getRootStore", () => ({
  default: () => ({
    uiStore: {
      addAlert: () => {},
      setPageNavigationConfirmation: () => {},
      setDirty: () => {},
    },
    unitStore: {
      getUnit: () => ({ id: 1, label: "items", category: "dimensionless", description: "" }),
    },
  }),
}));

class ResizeObserver {
  observe(): void {}
  unobserve(): void {}
  disconnect(): void {}
}

function renderTemplateForm() {
  const activeResult = makeMockTemplate();
  activeResult.editing = true;
  activeResult.lastEditInput = new Date();
  activeResult.currentlyEditableFields.add("fields");
  const rootStore = makeMockRootStore({
    searchStore: {
      activeResult,
      search: {
        activeResult,
        processingContextActions: false,
        fetcher: { basketSearch: false },
        batchEditableInstance: { loading: false, submittable: IsValid() },
      },
    },
    unitStore: {
      getUnit: () => ({ id: 1, label: "items", category: "dimensionless", description: "" }),
      unitsOfCategory: () => [],
    },
  });
  render(
    <ThemeProvider theme={materialTheme}>
      <storesContext.Provider value={rootStore}>
        <SynchroniseFormSections>
          <TemplateForm />
        </SynchroniseFormSections>
      </storesContext.Provider>
    </ThemeProvider>,
  );
}

describe("Template Form", () => {
  setupRealAppI18n();
  window.ResizeObserver = ResizeObserver;
  window.scrollTo = vi.fn();

  test("the collapsed Custom Fields section counts each new field left with a blank name", async () => {
    server.use(
      http.get("/userform/ajax/preference", () => HttpResponse.json({})),
      http.post("/userform/ajax/preference", () => HttpResponse.json({})),
    );
    const user = userEvent.setup();
    renderTemplateForm();
    const section = screen.getByRole("region", { name: "Custom Fields" });
    const collapseSection = async () => {
      await user.click(within(section).getByRole("button", { name: "Collapse section" }));
      return within(section).findByRole("button", { name: "Expand section" });
    };
    const expandSection = () => user.click(within(section).getByRole("button", { name: "Expand section" }));

    await expandSection();
    const addNewField = within(section).getByRole("button", { name: "Add new field" });
    await user.click(addNewField);
    await user.click(addNewField);
    let expand = await collapseSection();
    expect(expand).toHaveTextContent("2");
    expect(expand).toHaveAccessibleDescription("2 fields have errors");

    await expandSection();
    const [deleteFirst] = within(section).getAllByRole("button", {
      name: "Delete new field",
    });
    await user.click(deleteFirst);
    expand = await collapseSection();
    expect(expand).toHaveTextContent("1");
    expect(expand).toHaveAccessibleDescription("1 field has an error");
  });
});
