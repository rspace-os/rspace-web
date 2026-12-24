import { ThemeProvider } from "@mui/material/styles";
import { render, screen, within } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { describe, expect, test, vi } from "vitest";
import { findTableCell } from "@/__tests__/tableQueries";
import AlertContext from "../../../../stores/contexts/Alert";
import { containerAttrs, makeMockContainer } from "../../../../stores/models/__tests__/ContainerModel/mocking";
import { fieldAttrs } from "../../../../stores/models/__tests__/FieldModel/mocking";
import { makeMockSample } from "../../../../stores/models/__tests__/SampleModel/mocking";
import { makeMockSubSample, subsampleAttrs } from "../../../../stores/models/__tests__/SubSampleModel/mocking";
import { makeMockTemplate } from "../../../../stores/models/__tests__/TemplateModel/mocking";
import materialTheme from "../../../../theme";
import CreateDialog from "../CreateDialog";

vi.mock("../../../../stores/stores/getRootStore", () => ({
  default: () => ({
    unitStore: {
      getUnit: () => ({ label: "ml" }),
    },
    searchStore: {
      search: null,
      createNewContainer: () => {},
      createNewSample: () => {},
    },
    uiStore: {
      addAlert: () => {},
    },
    authStore: {
      isSynchronizing: false,
    },
    moveStore: {
      isMoving: false,
    },
  }),
}));
// Mock AlertContext

const mockAddAlert = vi.fn();
const createButton = () => screen.getByRole("button", { name: "common:actions.create" });
const nextButton = () => screen.getByRole("button", { name: "common:actions.next" });
describe("CreateDialog", () => {
  describe("Splitting", () => {
    test("Subsamples", async () => {
      const user = userEvent.setup();
      const subsample = makeMockSubSample({});
      vi.spyOn(subsample, "fetchAdditionalInfo").mockImplementation(() => Promise.resolve());
      render(
        <ThemeProvider theme={materialTheme}>
          <CreateDialog existingRecord={subsample} open={true} onClose={() => {}} />
        </ThemeProvider>,
      );
      await user.click(await screen.findByRole("radio", { name: "inventory:subsample.createOptions.split.label" }));
      expect(
        screen.getByRole("spinbutton", { name: "inventory:subsample.createOptions.split.countLabel" }),
      ).toBeVisible();
      expect(createButton()).toBeVisible();
    });
    test("Subsamples, with too many copies", async () => {
      const user = userEvent.setup();
      const subsample = makeMockSubSample({});
      vi.spyOn(subsample, "fetchAdditionalInfo").mockImplementation(() => Promise.resolve());
      render(
        <ThemeProvider theme={materialTheme}>
          <AlertContext.Provider value={{ addAlert: mockAddAlert, removeAlert: vi.fn() }}>
            <CreateDialog existingRecord={subsample} open={true} onClose={() => {}} />
          </AlertContext.Provider>
        </ThemeProvider>,
      );
      await user.click(await screen.findByRole("radio", { name: "inventory:subsample.createOptions.split.label" }));
      await user.type(
        screen.getByRole("spinbutton", { name: "inventory:subsample.createOptions.split.countLabel" }),
        "200",
      );
      expect(createButton()).toBeDisabled();
    });
    test("Samples, when there is one subsample", async () => {
      const user = userEvent.setup();
      const sample = makeMockSample({});
      vi.spyOn(sample, "fetchAdditionalInfo").mockImplementation(() => Promise.resolve());
      render(
        <ThemeProvider theme={materialTheme}>
          <CreateDialog existingRecord={sample} open={true} onClose={() => {}} />
        </ThemeProvider>,
      );
      expect(
        await screen.findByRole("radio", {
          name: "inventory:sample.createOptions.split.label",
        }),
      ).toBeEnabled();
      await user.click(
        screen.getByRole("radio", {
          name: "inventory:sample.createOptions.split.label",
        }),
      );
      expect(screen.getByRole("spinbutton", { name: "inventory:sample.createOptions.split.countLabel" })).toBeVisible();
      expect(createButton()).toBeVisible();
    });
    test("Samples, with too many copies", async () => {
      const user = userEvent.setup();
      const sample = makeMockSample({});
      vi.spyOn(sample, "fetchAdditionalInfo").mockImplementation(() => Promise.resolve());
      render(
        <ThemeProvider theme={materialTheme}>
          <AlertContext.Provider value={{ addAlert: mockAddAlert, removeAlert: vi.fn() }}>
            <CreateDialog existingRecord={sample} open={true} onClose={() => {}} />
          </AlertContext.Provider>
        </ThemeProvider>,
      );
      await user.click(
        await screen.findByRole("radio", {
          name: "inventory:sample.createOptions.split.label",
        }),
      );
      await user.type(
        screen.getByRole("spinbutton", { name: "inventory:sample.createOptions.split.countLabel" }),
        "200",
      );
      expect(createButton()).toBeDisabled();
    });
    test("Samples, when there are multiple subsamples", async () => {
      const sample = makeMockSample({
        subSamples: [subsampleAttrs(), subsampleAttrs()],
      });
      vi.spyOn(sample, "fetchAdditionalInfo").mockImplementation(() => Promise.resolve());
      render(
        <ThemeProvider theme={materialTheme}>
          <AlertContext.Provider value={{ addAlert: mockAddAlert, removeAlert: vi.fn() }}>
            <CreateDialog existingRecord={sample} open={true} onClose={() => {}} />
          </AlertContext.Provider>
        </ThemeProvider>,
      );
      expect(
        await screen.findByRole("radio", {
          name: "inventory:sample.createOptions.split.label",
        }),
      ).toBeDisabled();
    });
  });
  describe("New container in container", () => {
    test("Success case for list container", async () => {
      const user = userEvent.setup();
      const container = makeMockContainer({
        canStoreContainers: true,
        canStoreSamples: true,
      });
      vi.spyOn(container, "fetchAdditionalInfo").mockImplementation(() => Promise.resolve());
      render(
        <ThemeProvider theme={materialTheme}>
          <AlertContext.Provider value={{ addAlert: mockAddAlert, removeAlert: vi.fn() }}>
            <CreateDialog existingRecord={container} open={true} onClose={() => {}} />
          </AlertContext.Provider>
        </ThemeProvider>,
      );
      expect(
        await screen.findByRole("radio", {
          name: "inventory:container.createOptions.newContainer.label",
        }),
      ).toBeEnabled();
      await user.click(
        screen.getByRole("radio", {
          name: "inventory:container.createOptions.newContainer.label",
        }),
      );
      expect(screen.getByText("inventory:container.createOptions.location.listExplanation")).toBeVisible();

      expect(createButton()).toBeEnabled();
      await user.click(createButton());
    });
    test("A grid container's location picker does not let the user drag existing items", async () => {
      const user = userEvent.setup();
      const container = makeMockContainer({
        canStoreContainers: true,
        canStoreSamples: true,
        cType: "GRID",
        gridLayout: { columnsNumber: 2, rowsNumber: 2, columnsLabelType: "N123", rowsLabelType: "ABC" },
        locationsCount: 4,
        contentSummary: { totalCount: 1, subSampleCount: 0, containerCount: 1, instrumentCount: 0 },
        locations: [
          { id: 11, coordX: 1, coordY: 1, content: containerAttrs({ id: 9, globalId: "IC9", name: "Rack" }) },
        ],
      });
      vi.spyOn(container, "fetchAdditionalInfo").mockImplementation(() => Promise.resolve());
      render(
        <ThemeProvider theme={materialTheme}>
          <AlertContext.Provider value={{ addAlert: mockAddAlert, removeAlert: vi.fn() }}>
            <CreateDialog existingRecord={container} open={true} onClose={() => {}} />
          </AlertContext.Provider>
        </ThemeProvider>,
      );
      await user.click(
        await screen.findByRole("radio", { name: "inventory:container.createOptions.newContainer.label" }),
      );
      const [occupied] = (await screen.findAllByRole("cell")).filter((c) => c.hasAttribute("aria-selected"));
      expect(within(occupied).getByRole("button")).toHaveAttribute("aria-disabled", "true");
    });
    /*
     * Writing a test for picking locations in grid and visual containers is
     * near enough impossible due to the need for extensive mocking and
     * accessibility issues
     */
    test("Cannot store containers", async () => {
      const container = makeMockContainer({
        canStoreContainers: false,
        canStoreSamples: true,
      });
      vi.spyOn(container, "fetchAdditionalInfo").mockImplementation(() => Promise.resolve());
      render(
        <ThemeProvider theme={materialTheme}>
          <AlertContext.Provider value={{ addAlert: mockAddAlert, removeAlert: vi.fn() }}>
            <CreateDialog existingRecord={container} open={true} onClose={() => {}} />
          </AlertContext.Provider>
        </ThemeProvider>,
      );
      expect(
        await screen.findByRole("radio", {
          name: "inventory:container.createOptions.newContainer.label",
        }),
      ).toBeDisabled();
    });
  });
  describe("New sample in container", () => {
    test("Success case for list containers", async () => {
      const user = userEvent.setup();
      const container = makeMockContainer({
        canStoreContainers: true,
        canStoreSamples: true,
      });
      vi.spyOn(container, "fetchAdditionalInfo").mockImplementation(() => Promise.resolve());
      render(
        <ThemeProvider theme={materialTheme}>
          <AlertContext.Provider value={{ addAlert: vi.fn(), removeAlert: vi.fn() }}>
            <CreateDialog existingRecord={container} open={true} onClose={() => {}} />
          </AlertContext.Provider>
        </ThemeProvider>,
      );
      expect(
        await screen.findByRole("radio", {
          name: "inventory:container.createOptions.newSample.label",
        }),
      ).toBeEnabled();
      await user.click(
        screen.getByRole("radio", {
          name: "inventory:container.createOptions.newSample.label",
        }),
      );
      expect(screen.getByText("inventory:sample.createOptions.location.listExplanation")).toBeVisible();
      expect(createButton()).toBeEnabled();
      await user.click(createButton());
    });
    /*
     * Writing a test for picking locations in grid and visual containers is
     * near enough impossible due to the need for extensive mocking and
     * accessibility issues
     */
    test("Cannot store samples", async () => {
      const container = makeMockContainer({
        canStoreContainers: true,
        canStoreSamples: false,
      });
      vi.spyOn(container, "fetchAdditionalInfo").mockImplementation(() => Promise.resolve());
      render(
        <ThemeProvider theme={materialTheme}>
          <AlertContext.Provider value={{ addAlert: mockAddAlert, removeAlert: vi.fn() }}>
            <CreateDialog existingRecord={container} open={true} onClose={() => {}} />
          </AlertContext.Provider>
        </ThemeProvider>,
      );
      expect(
        await screen.findByRole("radio", {
          name: "inventory:container.createOptions.newSample.label",
        }),
      ).toBeDisabled();
    });
  });
  describe("New sample from template", () => {
    test("Success case", async () => {
      const user = userEvent.setup();
      const template = makeMockTemplate({});
      vi.spyOn(template, "fetchAdditionalInfo").mockImplementation(() => Promise.resolve());
      render(
        <ThemeProvider theme={materialTheme}>
          <AlertContext.Provider value={{ addAlert: mockAddAlert, removeAlert: vi.fn() }}>
            <CreateDialog existingRecord={template} open={true} onClose={() => {}} />
          </AlertContext.Provider>
        </ThemeProvider>,
      );
      expect(
        await screen.findByRole("radio", {
          name: "inventory:template.createOptions.sample.label",
        }),
      ).toBeEnabled();
      await user.click(
        screen.getByRole("radio", {
          name: "inventory:template.createOptions.sample.label",
        }),
      );
    });
  });
  describe("New template from sample", () => {
    test("Default values display local times without a date", async () => {
      const user = userEvent.setup();
      const sample = makeMockSample({
        fields: [
          fieldAttrs({ id: 1, name: "Collection time", type: "time", content: "14:30" }),
          fieldAttrs({ id: 2, name: "Collection date", type: "date", content: "2026-11-05" }),
          fieldAttrs({ id: 3, name: "Unset time", type: "time", content: "" }),
          fieldAttrs({
            id: 4,
            name: "Medium",
            type: "choice",
            definition: { options: ["Agar", "Broth"] },
            selectedOptions: ["Broth"],
          }),
        ],
      });
      vi.spyOn(sample, "fetchAdditionalInfo").mockResolvedValue();
      render(
        <ThemeProvider theme={materialTheme}>
          <CreateDialog existingRecord={sample} open={true} onClose={() => {}} />
        </ThemeProvider>,
      );
      await user.click(await screen.findByRole("radio", { name: "inventory:sample.createOptions.template.label" }));
      await user.type(screen.getByRole("textbox", { name: "inventory:createOptions.common.name" }), "Timed template");
      await user.click(nextButton());

      const table = await screen.findByRole("table");
      const defaultValueCell = (rowIndex: number) =>
        findTableCell(table, {
          columnHeading: "inventory:contextMenu.createDialog.columns.defaultValue",
          rowIndex,
        });
      expect(within(await defaultValueCell(0)).getByText("14:30", { exact: true })).toBeInTheDocument();
      expect(await defaultValueCell(1)).toHaveTextContent("2026-11-05");
      expect(await defaultValueCell(2)).toBeEmptyDOMElement();
      expect(await defaultValueCell(3)).toHaveTextContent("Broth");
    });
    test("No fields", async () => {
      const user = userEvent.setup();
      const sample = makeMockSample({});
      vi.spyOn(sample, "fetchAdditionalInfo").mockImplementation(() => Promise.resolve());
      render(
        <ThemeProvider theme={materialTheme}>
          <AlertContext.Provider value={{ addAlert: mockAddAlert, removeAlert: vi.fn() }}>
            <CreateDialog existingRecord={sample} open={true} onClose={() => {}} />
          </AlertContext.Provider>
        </ThemeProvider>,
      );
      expect(
        await screen.findByRole("radio", {
          name: "inventory:sample.createOptions.template.label",
        }),
      ).toBeEnabled();
      await user.click(
        screen.getByRole("radio", {
          name: "inventory:sample.createOptions.template.label",
        }),
      );
      await user.type(screen.getByRole("textbox", { name: "inventory:createOptions.common.name" }), "New template");

      await user.click(nextButton());
      expect(screen.getByText("inventory:contextMenu.createDialog.noFields")).toBeVisible();
      expect(createButton()).toBeEnabled();
    });
    test("Name that's too short", async () => {
      const user = userEvent.setup();
      const sample = makeMockSample({});
      vi.spyOn(sample, "fetchAdditionalInfo").mockImplementation(() => Promise.resolve());
      render(
        <ThemeProvider theme={materialTheme}>
          <AlertContext.Provider value={{ addAlert: mockAddAlert, removeAlert: vi.fn() }}>
            <CreateDialog existingRecord={sample} open={true} onClose={() => {}} />
          </AlertContext.Provider>
        </ThemeProvider>,
      );
      expect(
        await screen.findByRole("radio", {
          name: "inventory:sample.createOptions.template.label",
        }),
      ).toBeEnabled();
      await user.click(
        screen.getByRole("radio", {
          name: "inventory:sample.createOptions.template.label",
        }),
      );

      await user.type(screen.getByRole("textbox", { name: "inventory:createOptions.common.name" }), "x");
      expect(nextButton()).toBeDisabled();
    });
  });
  describe("New subsamples without splitting", () => {
    test("Success case", async () => {
      const user = userEvent.setup();
      const sample = makeMockSample({});
      vi.spyOn(sample, "fetchAdditionalInfo").mockImplementation(() => Promise.resolve());
      render(
        <ThemeProvider theme={materialTheme}>
          <AlertContext.Provider value={{ addAlert: mockAddAlert, removeAlert: vi.fn() }}>
            <CreateDialog existingRecord={sample} open={true} onClose={() => {}} />
          </AlertContext.Provider>
        </ThemeProvider>,
      );
      expect(
        await screen.findByRole("radio", {
          name: "inventory:sample.createOptions.newSubsamples.label",
        }),
      ).toBeEnabled();
      await user.click(
        screen.getByRole("radio", {
          name: "inventory:sample.createOptions.newSubsamples.label",
        }),
      );
      expect(
        screen.getByRole("spinbutton", { name: "inventory:sample.createOptions.newSubsamples.countLabel" }),
      ).toBeVisible();
      await user.type(
        screen.getByRole("spinbutton", { name: "inventory:sample.createOptions.newSubsamples.countLabel" }),
        "4",
      );
      expect(createButton()).toBeVisible();

      expect(createButton()).toBeDisabled();
      expect(nextButton()).toBeVisible();

      await user.click(nextButton());
      expect(
        screen.getByRole("spinbutton", { name: "inventory:sample.createOptions.newSubsamples.quantityLabel" }),
      ).toBeVisible();
      expect(createButton()).toBeEnabled();
      await user.type(
        screen.getByRole("spinbutton", { name: "inventory:sample.createOptions.newSubsamples.quantityLabel" }),
        "4",
      );
    });
    test.each(["0", "101"])("A count of %s disables Next", async (count) => {
      const user = userEvent.setup();
      const sample = makeMockSample({});
      vi.spyOn(sample, "fetchAdditionalInfo").mockImplementation(() => Promise.resolve());
      render(
        <ThemeProvider theme={materialTheme}>
          <CreateDialog existingRecord={sample} open={true} onClose={() => {}} />
        </ThemeProvider>,
      );
      await user.click(
        await screen.findByRole("radio", {
          name: "inventory:sample.createOptions.newSubsamples.label",
        }),
      );
      const countField = screen.getByRole("spinbutton", {
        name: "inventory:sample.createOptions.newSubsamples.countLabel",
      });
      await user.clear(countField);
      await user.type(countField, count);

      expect(nextButton()).toBeDisabled();
    });
    test("Clearing the quantity field disables the submit button", async () => {
      const user = userEvent.setup();
      const sample = makeMockSample({});
      vi.spyOn(sample, "fetchAdditionalInfo").mockImplementation(() => Promise.resolve());
      render(
        <ThemeProvider theme={materialTheme}>
          <CreateDialog existingRecord={sample} open={true} onClose={() => {}} />
        </ThemeProvider>,
      );
      expect(
        await screen.findByRole("radio", {
          name: "inventory:sample.createOptions.newSubsamples.label",
        }),
      ).toBeEnabled();
      await user.click(
        screen.getByRole("radio", {
          name: "inventory:sample.createOptions.newSubsamples.label",
        }),
      );

      await user.click(nextButton());
      expect(createButton()).toBeEnabled();
      await user.clear(
        screen.getByRole("spinbutton", { name: "inventory:sample.createOptions.newSubsamples.quantityLabel" }),
      );
      expect(createButton()).toBeDisabled();
    });
  });
});
