import { describe, expect, test, vi } from "vitest";
import "@/__tests__/__mocks__/matchMedia";
import { ThemeProvider } from "@mui/material/styles";
import { render, screen } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { makeMockSample } from "../../../../../stores/models/__tests__/SampleModel/mocking";
import materialTheme from "../../../../../theme";
import Fields from "../Fields";

vi.mock("../../../../../components/Ketcher/KetcherDialog", () => ({
  default: vi.fn(() => <div></div>),
}));
describe("Fields", () => {
  describe("Sample with number field behaves correctly.", () => {
    test("Checks validity of input", async () => {
      const user = userEvent.setup();
      const INITIAL_VALUE = "2";
      const activeResult = makeMockSample({
        fields: [
          {
            attachment: null,
            columnIndex: 1,
            content: INITIAL_VALUE,
            definition: null,
            globalId: "SF19",
            id: 19,
            mandatory: false,
            name: "MyNumber",
            selectedOptions: null,
            type: "number",
          },
        ],
      });
      activeResult.setFieldEditable("fields", true);
      vi.spyOn(activeResult, "setAttributesDirty").mockImplementation(() => {});
      const { container } = render(
        <ThemeProvider theme={materialTheme}>
          <Fields onErrorStateChange={() => {}} sample={activeResult} />
        </ThemeProvider>,
      );
      const input = screen.getByDisplayValue<HTMLInputElement>(INITIAL_VALUE);
      vi.spyOn(input, "checkValidity").mockReturnValue(false);
      await user.clear(input);
      expect(container).toMatchTextContent("Invalid value. Please enter a valid value.");
    });
    test("Passed step='any' to input", () => {
      const INITIAL_VALUE = "2";
      const activeResult = makeMockSample({
        fields: [
          {
            attachment: null,
            columnIndex: 1,
            content: INITIAL_VALUE,
            definition: null,
            globalId: "SF19",
            id: 19,
            mandatory: false,
            name: "MyNumber",
            selectedOptions: null,
            type: "number",
          },
        ],
      });
      vi.spyOn(activeResult, "setAttributesDirty").mockImplementation(() => {});
      render(
        <ThemeProvider theme={materialTheme}>
          <Fields onErrorStateChange={() => {}} sample={activeResult} />
        </ThemeProvider>,
      );
      const input = screen.getByDisplayValue(INITIAL_VALUE);
      expect(input).toHaveAttribute("step", "any");
    });
    test("Shows a stored number the input would empty, such as 42., as 42", () => {
      const sample = makeMockSample({
        fields: [
          {
            attachment: null,
            columnIndex: 1,
            content: "42.",
            definition: null,
            globalId: "SF19",
            id: 19,
            mandatory: false,
            name: "MyNumber",
            selectedOptions: null,
            type: "number",
          },
        ],
      });
      sample.setFieldEditable("fields", true);
      render(
        <ThemeProvider theme={materialTheme}>
          <Fields onErrorStateChange={() => {}} sample={sample} />
        </ThemeProvider>,
      );
      expect(screen.getByRole<HTMLInputElement>("spinbutton", { name: "MyNumber" }).value).toBe("42");
    });
    test.each(["0x1F", "9007199254740993L"])(
      "Shows a stored %s, which a number input cannot hold, as stored and saves it unedited",
      async (stored) => {
        const user = userEvent.setup();
        const sample = makeMockSample({
          fields: [
            {
              attachment: null,
              columnIndex: 1,
              content: stored,
              definition: null,
              globalId: "SF19",
              id: 19,
              mandatory: false,
              name: "MyNumber",
              selectedOptions: null,
              type: "number",
            },
          ],
        });
        sample.setFieldEditable("fields", true);
        render(
          <ThemeProvider theme={materialTheme}>
            <Fields onErrorStateChange={() => {}} sample={sample} />
          </ThemeProvider>,
        );
        const [field] = sample.fields;

        expect(screen.getByRole<HTMLInputElement>("textbox", { name: "MyNumber" }).value).toBe(stored);
        expect(field.paramsForBackend).toMatchObject({ content: stored });

        await user.type(screen.getByRole("textbox", { name: "MyNumber" }), "x");
        expect(field.error).toBe(true);

        await user.clear(screen.getByRole("textbox", { name: "MyNumber" }));
        await user.type(screen.getByRole("spinbutton", { name: "MyNumber" }), "31");
        expect(screen.getByRole<HTMLInputElement>("spinbutton", { name: "MyNumber" }).value).toBe("31");
        expect(field.paramsForBackend).toMatchObject({ content: "31" });
      },
    );
  });

  test("Sample with time field accepts a valid time", async () => {
    const user = userEvent.setup();
    const sample = makeMockSample({
      fields: [
        {
          attachment: null,
          columnIndex: 1,
          content: "",
          definition: null,
          globalId: "SF20",
          id: 20,
          mandatory: false,
          name: "Start time",
          selectedOptions: null,
          type: "time",
        },
      ],
    });
    sample.currentlyEditableFields.add("fields");
    render(
      <ThemeProvider theme={materialTheme}>
        <Fields onErrorStateChange={() => {}} sample={sample} />
      </ThemeProvider>,
    );

    await user.click(screen.getByRole("spinbutton", { name: "Hours" }));
    await user.keyboard("0930");

    expect(sample.fields[0].content).toBe("09:30");
    expect(sample.fields[0].validate().isOk).toBe(true);
  });

  test("Sample with URI field marks a value the server cannot parse invalid until it is corrected", async () => {
    const user = userEvent.setup();
    const sample = makeMockSample({
      fields: [
        {
          attachment: null,
          columnIndex: 1,
          content: "",
          definition: null,
          globalId: "SF21",
          id: 21,
          mandatory: false,
          name: "Protocol",
          selectedOptions: null,
          type: "uri",
        },
      ],
    });
    sample.currentlyEditableFields.add("fields");
    render(
      <ThemeProvider theme={materialTheme}>
        <Fields onErrorStateChange={() => {}} sample={sample} />
      </ThemeProvider>,
    );
    const textbox = screen.getByRole("textbox", { name: "Protocol" });

    await user.type(textbox, "https://lab.example.org/protocol 7");
    expect(sample.fields[0].validate().isOk).toBe(false);

    await user.clear(textbox);
    await user.type(textbox, "protocols/7.pdf");
    expect(sample.fields[0].validate().isOk).toBe(true);
  });

  test("Sample with date field refuses an impossible date until it is corrected", async () => {
    const user = userEvent.setup();
    const sample = makeMockSample({
      fields: [
        {
          attachment: null,
          columnIndex: 1,
          content: "",
          definition: null,
          globalId: "SF22",
          id: 22,
          mandatory: false,
          name: "Collected on",
          selectedOptions: null,
          type: "date",
        },
      ],
    });
    sample.currentlyEditableFields.add("fields");
    render(
      <ThemeProvider theme={materialTheme}>
        <Fields onErrorStateChange={() => {}} sample={sample} />
      </ThemeProvider>,
    );

    await user.click(screen.getByRole("spinbutton", { name: "Year" }));
    await user.keyboard("20240230");
    expect(sample.fields[0].validate().isOk).toBe(false);

    await user.keyboard("15");
    expect(sample.fields[0].content).toBe("2024-02-15");
    expect(sample.fields[0].validate().isOk).toBe(true);
  });
});
