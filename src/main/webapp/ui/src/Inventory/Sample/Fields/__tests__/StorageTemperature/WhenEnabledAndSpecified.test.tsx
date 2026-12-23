import Button from "@mui/material/Button";
import { ThemeProvider } from "@mui/material/styles";
import { render, screen, within } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { useState } from "react";
import { describe, expect, test, vi } from "vitest";
import { CELSIUS, FAHRENHEIT, KELVIN, type Temperature } from "../../../../../stores/definitions/Units";
import materialTheme from "../../../../../theme";
import SpecifiedStorageTemperature from "../../SpecifiedStorageTemperature";

type Temperatures = { storageTempMin: Temperature; storageTempMax: Temperature };

const range = (min: number, max: number, unitId: Temperature["unitId"]): Temperatures => ({
  storageTempMin: { numericValue: min, unitId },
  storageTempMax: { numericValue: max, unitId },
});

/** Holds the temperatures the way the sample does, so emitted values come back as props. */
function Harness({
  initial,
  onSave = () => {},
  onErrorStateChange = () => {},
  replacement,
  canUntick = false,
}: {
  initial: Temperatures;
  onSave?: (temperatures: Temperatures) => void;
  onErrorStateChange?: (hasError: boolean) => void;
  replacement?: Temperatures;
  canUntick?: boolean;
}) {
  const [temperatures, setTemperatures] = useState(initial);
  const [disabled, setDisabled] = useState(false);
  return (
    <ThemeProvider theme={materialTheme}>
      <SpecifiedStorageTemperature
        storageTempMin={temperatures.storageTempMin}
        storageTempMax={temperatures.storageTempMax}
        setTemperatures={(next) => {
          setTemperatures(next);
          onSave(next);
        }}
        disabled={disabled}
        canChooseWhichToEdit={canUntick}
        setFieldEditable={(editable) => setDisabled(!editable)}
        onErrorStateChange={onErrorStateChange}
      />
      {replacement && <Button onClick={() => setTemperatures(replacement)}>{"Switch record"}</Button>}
    </ThemeProvider>
  );
}

const minField = () => screen.getByRole("textbox", { name: /storageTemperature\.min$/ });
const maxField = () => screen.getByRole("textbox", { name: /storageTemperature\.max$/ });

async function switchUnit(user: ReturnType<typeof userEvent.setup>, unitLabel: string) {
  await user.click(screen.getByRole("combobox"));
  await user.click(within(screen.getByRole("listbox")).getByRole("option", { name: unitLabel }));
}

describe("SpecifiedStorageTemperature", () => {
  test("A decimal value is saved as typed and shown again when reopened.", async () => {
    const user = userEvent.setup();
    const onSave = vi.fn<(temperatures: Temperatures) => void>();
    const { unmount } = render(<Harness initial={range(-90, -70, CELSIUS)} onSave={onSave} />);

    await user.clear(minField());
    await user.type(minField(), "-80.5");

    const saved = onSave.mock.lastCall?.[0];
    expect(saved?.storageTempMin.numericValue).toBe(-80.5);
    unmount();
    render(<Harness initial={saved ?? range(0, 0, CELSIUS)} />);
    expect(minField()).toHaveValue("-80.5");
  });

  test("More than 3 decimal places shows an error and is not rounded.", async () => {
    const user = userEvent.setup();
    const onSave = vi.fn<(temperatures: Temperatures) => void>();
    const onErrorStateChange = vi.fn<(hasError: boolean) => void>();
    render(<Harness initial={range(2, 8, CELSIUS)} onSave={onSave} onErrorStateChange={onErrorStateChange} />);

    await user.clear(maxField());
    await user.type(maxField(), "4.1234");

    expect(maxField()).toHaveValue("4.1234");
    expect(maxField()).toHaveAttribute("aria-invalid", "true");
    expect(screen.getByText("inventory:sample.fields.storageTemperature.tooManyDecimals")).toBeInTheDocument();
    expect(onSave.mock.lastCall?.[0].storageTempMax.numericValue).toBe(4.1234);
    expect(onErrorStateChange).toHaveBeenLastCalledWith(true);
  });

  test.each([
    ["4.05", "4"],
    ["-0.5", "1"],
  ])("Typing %s one character at a time keeps every character.", async (typed, start) => {
    const user = userEvent.setup();
    render(<Harness initial={range(Number(start), 10, CELSIUS)} />);

    await user.clear(minField());
    await user.type(minField(), typed);

    expect(minField()).toHaveValue(typed);
  });

  test("A lone minus sign stays on screen and reports an error.", async () => {
    const user = userEvent.setup();
    const onSave = vi.fn<(temperatures: Temperatures) => void>();
    const onErrorStateChange = vi.fn<(hasError: boolean) => void>();
    render(<Harness initial={range(-90, -70, CELSIUS)} onSave={onSave} onErrorStateChange={onErrorStateChange} />);

    await user.clear(minField());
    await user.type(minField(), "-");

    expect(minField()).toHaveValue("-");
    expect(onSave.mock.lastCall?.[0].storageTempMin.numericValue).toBeNaN();
    expect(onErrorStateChange).toHaveBeenLastCalledWith(true);
  });

  test("A trailing decimal point is read as the number before it, as in the operation wizard.", async () => {
    const user = userEvent.setup();
    const onSave = vi.fn<(temperatures: Temperatures) => void>();
    render(<Harness initial={range(-90, -70, CELSIUS)} onSave={onSave} />);

    await user.clear(minField());
    await user.type(minField(), "-80.");

    expect(minField()).toHaveValue("-80.");
    expect(onSave.mock.lastCall?.[0].storageTempMin.numericValue).toBe(-80);
  });

  test("Both inputs are described by the error message.", async () => {
    const user = userEvent.setup();
    render(<Harness initial={range(2, 8, CELSIUS)} />);

    await user.clear(minField());
    await user.type(minField(), "-300");

    const message = "inventory:sample.fields.storageTemperature.belowAbsoluteZero";
    expect(screen.getByRole("status")).toHaveTextContent(message);
    expect(minField()).toHaveAccessibleDescription(message);
    expect(maxField()).toHaveAccessibleDescription(message);
  });

  test("Switching °F to °C and back restores the values entered.", async () => {
    const user = userEvent.setup();
    const onSave = vi.fn<(temperatures: Temperatures) => void>();
    render(<Harness initial={range(-199, -100, FAHRENHEIT)} onSave={onSave} />);

    await switchUnit(user, "°C");
    expect(minField()).toHaveValue("-128.333");
    await switchUnit(user, "°F");

    expect(minField()).toHaveValue("-199");
    expect(maxField()).toHaveValue("-100");
    expect(onSave).toHaveBeenLastCalledWith(range(-199, -100, FAHRENHEIT));
  });

  test("Editing one bound between unit switches still restores the other as entered.", async () => {
    const user = userEvent.setup();
    const onSave = vi.fn<(temperatures: Temperatures) => void>();
    render(<Harness initial={range(-199, -100, FAHRENHEIT)} onSave={onSave} />);

    await switchUnit(user, "°C");
    await user.clear(maxField());
    await user.type(maxField(), "-70");
    await switchUnit(user, "°F");

    expect(minField()).toHaveValue("-199");
    expect(onSave).toHaveBeenLastCalledWith(range(-199, -94, FAHRENHEIT));
  });

  test("A restored bound that would cross the edited one is converted from what is shown.", async () => {
    const user = userEvent.setup();
    const onSave = vi.fn<(temperatures: Temperatures) => void>();
    render(<Harness initial={range(-199, -100, FAHRENHEIT)} onSave={onSave} />);

    await switchUnit(user, "°C");
    await user.clear(minField());
    await user.paste("-73.333");
    await switchUnit(user, "°F");

    expect(onSave).toHaveBeenLastCalledWith(range(-99.999, -99.999, FAHRENHEIT));
  });

  test("An invalid value does not move the other bound, so correcting it clears every error.", async () => {
    const user = userEvent.setup();
    const onErrorStateChange = vi.fn<(hasError: boolean) => void>();
    render(<Harness initial={range(-80.123, -70, CELSIUS)} onErrorStateChange={onErrorStateChange} />);

    await user.clear(maxField());
    await user.type(maxField(), "-80.1234");
    await user.type(maxField(), "{Backspace}");

    expect(minField()).toHaveValue("-80.123");
    expect(minField()).not.toHaveAttribute("aria-invalid", "true");
    expect(maxField()).not.toHaveAttribute("aria-invalid", "true");
    expect(onErrorStateChange).toHaveBeenLastCalledWith(false);
  });

  test("A unit switch after the record changes converts the new values.", async () => {
    const user = userEvent.setup();
    render(<Harness initial={range(-199, -100, FAHRENHEIT)} replacement={range(10, 20, CELSIUS)} />);

    await switchUnit(user, "°C");
    await user.click(screen.getByRole("button", { name: "Switch record" }));
    await switchUnit(user, "°F");

    expect(minField()).toHaveValue("50");
    expect(maxField()).toHaveValue("68");
  });

  test("Replacing invalid values from outside clears the reported error.", async () => {
    const user = userEvent.setup();
    const onErrorStateChange = vi.fn<(hasError: boolean) => void>();
    render(
      <Harness
        initial={range(2, 8, CELSIUS)}
        replacement={range(10, 20, CELSIUS)}
        onErrorStateChange={onErrorStateChange}
      />,
    );

    await user.clear(minField());
    await user.type(minField(), "-300");
    expect(onErrorStateChange).toHaveBeenLastCalledWith(true);
    await user.click(screen.getByRole("button", { name: "Switch record" }));

    expect(onErrorStateChange).toHaveBeenLastCalledWith(false);
    expect(minField()).not.toHaveAccessibleDescription();
  });

  test("0 K in °F is -459.67 with no error.", async () => {
    const user = userEvent.setup();
    const onErrorStateChange = vi.fn<(hasError: boolean) => void>();
    render(<Harness initial={range(0, 0, KELVIN)} onErrorStateChange={onErrorStateChange} />);

    await switchUnit(user, "°F");

    expect(minField()).toHaveValue("-459.67");
    expect(minField()).not.toHaveAttribute("aria-invalid", "true");
    expect(screen.queryByText("inventory:sample.fields.storageTemperature.belowAbsoluteZero")).not.toBeInTheDocument();
    expect(onErrorStateChange).toHaveBeenLastCalledWith(false);
  });

  test("A value saved through the API at -273.1 °C opens without an error.", () => {
    render(<Harness initial={range(-273.1, -273.1, CELSIUS)} />);

    expect(minField()).toHaveValue("-273.1");
    expect(minField()).not.toHaveAttribute("aria-invalid", "true");
    expect(screen.queryByText("inventory:sample.fields.storageTemperature.belowAbsoluteZero")).not.toBeInTheDocument();
  });

  test("The error state is reported as an error, and a preset clears it.", async () => {
    const user = userEvent.setup();
    const onErrorStateChange = vi.fn<(hasError: boolean) => void>();
    render(<Harness initial={range(2, 8, CELSIUS)} onErrorStateChange={onErrorStateChange} />);

    await user.clear(minField());
    await user.type(minField(), "-300");
    expect(onErrorStateChange).toHaveBeenLastCalledWith(true);

    await user.click(screen.getByRole("button", { name: "inventory:sample.fields.storageTemperature.presets.frozen" }));
    expect(onErrorStateChange).toHaveBeenLastCalledWith(false);
  });

  test("A value with too many decimal places blocks the unit switch, so it cannot be rounded away.", async () => {
    const user = userEvent.setup();
    render(<Harness initial={range(2, 8, CELSIUS)} />);

    await user.clear(maxField());
    await user.type(maxField(), "4.1234");

    expect(screen.getByRole("combobox")).toHaveAttribute("aria-disabled", "true");
  });

  test("A value below absolute zero with too many decimal places also blocks the unit switch.", async () => {
    const user = userEvent.setup();
    render(<Harness initial={range(2, 8, CELSIUS)} />);

    await user.clear(minField());
    await user.type(minField(), "-300.1234");

    expect(screen.getByRole("combobox")).toHaveAttribute("aria-disabled", "true");
  });

  test("A value below absolute zero can still be corrected by switching unit.", async () => {
    const user = userEvent.setup();
    render(<Harness initial={range(2, 8, CELSIUS)} />);

    await user.clear(minField());
    await user.type(minField(), "-300");
    await switchUnit(user, "K");

    expect(minField()).toHaveValue("-26.85");
  });

  test("Unticking the field in a batch edit clears its reported error, and ticking it restores it.", async () => {
    const user = userEvent.setup();
    const onErrorStateChange = vi.fn<(hasError: boolean) => void>();
    render(<Harness initial={range(2, 8, CELSIUS)} canUntick onErrorStateChange={onErrorStateChange} />);

    await user.clear(minField());
    await user.type(minField(), "-300");
    expect(onErrorStateChange).toHaveBeenLastCalledWith(true);
    await user.click(screen.getByRole("checkbox"));
    expect(onErrorStateChange).toHaveBeenLastCalledWith(false);
    await user.click(screen.getByRole("checkbox"));

    expect(onErrorStateChange).toHaveBeenLastCalledWith(true);
  });
});
