import { render, screen } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import React from "react";
import { beforeAll, describe, expect, it, vi } from "vitest";
import { createRealI18nWrapper } from "@/__tests__/helpers/realI18n";
import common from "@/modules/common/i18n/locales/en-US/common.json";
import inventory from "@/modules/common/i18n/locales/en-US/inventory.json";
import type SubSampleModel from "@/stores/models/SubSampleModel";
import OperationDetailsStep from "../OperationDetailsStep";
import type { InventoryOperation } from "../operations";
import { operations } from "../operations";
import type { OperationInputs } from "../types";

let InEnglish: React.ComponentType<{ children: React.ReactNode }>;
beforeAll(async () => {
  InEnglish = await createRealI18nWrapper({ resources: { common, inventory }, defaultNS: "common" });
});

vi.mock("@/components/Inputs/UnitSelect", () => ({
  default: ({
    disabled,
    value,
    handleChange,
    categories,
    ariaLabel,
  }: {
    ariaLabel?: string;
    disabled?: boolean;
    value: number;
    handleChange: React.ChangeEventHandler<HTMLSelectElement>;
    categories: Array<string>;
  }) => (
    <select
      data-testid="unit-select"
      aria-label={ariaLabel}
      data-categories={JSON.stringify(categories)}
      disabled={disabled}
      value={value}
      onChange={handleChange}
    >
      <option value={2} />
      <option value={3} />
    </select>
  ),
}));

const operation = {
  key: "derive",
  labelKey: "operations.derive.label",
  descriptionKey: "operations.derive.description",
  documentationStep: true,
  inputs: [
    { key: "eachAmount", type: "quantity", labelKey: "operations.fields.eachAmount" },
    { key: "amountTaken", type: "quantity", labelKey: "operations.fields.amountTaken" },
  ],
  effect: {
    nameFrom: "sampleName",
    countFrom: "count",
    eachAmountFrom: "eachAmount",
    amountTakenFrom: "amountTaken",
    links: [],
  },
} as unknown as InventoryOperation;

const CELSIUS_UNIT = 8;

const origin = {
  quantity: { numericValue: 10, unitId: 3 },
  quantityCategory: "volume",
} as unknown as SubSampleModel;

const values: OperationInputs = {
  eachAmount: { numericValue: 5, unitId: 3 },
  amountTaken: { numericValue: 10, unitId: 3 },
};
const processOperation = {
  ...operation,
  inputs: [
    { key: "processName", type: "text", labelKey: "operations.fields.processName", required: true },
    ...operation.inputs,
  ],
  effect: { ...operation.effect, processNameFrom: "processName" },
} as unknown as InventoryOperation;
const nameOperation = {
  ...operation,
  inputs: [
    { key: "processName", type: "text", labelKey: "operations.fields.processName", required: true },
    { key: "sampleName", type: "text", labelKey: "operations.fields.sampleName", required: true },
    ...operation.inputs,
  ],
  effect: { ...operation.effect, processNameFrom: "processName", nameFrom: "sampleName" },
} as unknown as InventoryOperation;

/** The derive operation reshaped into a single temperature input, which is all these tests read. */
const tempOp = (bounds: { minCelsius?: number; maxCelsius?: number }): InventoryOperation =>
  ({
    ...operation,
    inputs: [{ key: "storageTemp", type: "temperature", labelKey: "operations.fields.storageTemp", ...bounds }],
    effect: { ...operation.effect, storageTempFrom: "storageTemp" },
  }) as unknown as InventoryOperation;

describe("OperationDetailsStep", () => {
  it("renders the quantity unit dropdowns enabled (user can pick the unit)", () => {
    render(
      <OperationDetailsStep
        operation={operation}
        origin={origin}
        values={values}
        onChange={() => undefined}
        section="amounts"
      />,
    );
    const selects = screen.getAllByTestId("unit-select");
    expect(selects).toHaveLength(2);
    for (const select of selects) expect(select).not.toBeDisabled();
  });

  it("uses the override category for the created amount but keeps amount-taken on the origin's type", () => {
    const massOrigin = {
      quantity: { numericValue: 10, unitId: 5 },
      quantityCategory: "mass",
    } as unknown as SubSampleModel;
    render(
      <OperationDetailsStep
        operation={operation}
        origin={massOrigin}
        values={values}
        onChange={() => undefined}
        section="amounts"
        unitCategories={["volume"]}
      />,
    );
    const selects = screen.getAllByTestId("unit-select");
    // input order matches the config: eachAmount (created) then amountTaken (removed from the origin)
    expect(selects[0]).toHaveAttribute("data-categories", '["volume"]');
    expect(selects[1]).toHaveAttribute("data-categories", '["mass"]');
  });

  it("renders the amount fields on the amounts section and the names on the details section", () => {
    const { rerender } = render(
      <OperationDetailsStep operation={processOperation} origin={origin} values={values} onChange={() => undefined} />,
    );
    expect(screen.getByRole("combobox", { name: /fields\.processName/i })).toBeInTheDocument();
    expect(screen.queryAllByTestId("unit-select")).toHaveLength(0);
    rerender(
      <OperationDetailsStep
        operation={processOperation}
        origin={origin}
        values={values}
        onChange={() => undefined}
        section="amounts"
      />,
    );
    expect(screen.queryByRole("combobox", { name: /fields\.processName/i })).not.toBeInTheDocument();
    expect(screen.getAllByTestId("unit-select")).toHaveLength(2);
  });

  it("does not accept a minus sign on an amount: the field keeps its value and reports nothing", async () => {
    const onChange = vi.fn();
    render(
      <OperationDetailsStep
        operation={operation}
        origin={origin}
        values={values}
        onChange={onChange}
        section="amounts"
      />,
    );
    const field = screen.getAllByRole("textbox")[0];
    await userEvent.setup().type(field, "-");
    expect(field).toHaveValue("5");
    expect(onChange).not.toHaveBeenCalled();
  });

  it("offers the decimal keypad on an amount field", () => {
    render(
      <OperationDetailsStep
        operation={operation}
        origin={origin}
        values={values}
        onChange={() => undefined}
        section="amounts"
      />,
    );
    expect(screen.getByLabelText(/fields\.eachAmount/i)).toHaveAttribute("inputmode", "decimal");
  });

  it("keeps an amount above the maximum as typed and flags it at the field", async () => {
    const Parent = () => {
      const [state, setState] = React.useState<OperationInputs>(values);
      return (
        <OperationDetailsStep
          operation={operation}
          origin={origin}
          values={state}
          onChange={setState}
          section="amounts"
        />
      );
    };
    render(<Parent />);
    const user = userEvent.setup();
    const field = screen.getByLabelText(/fields\.eachAmount/i);
    await user.clear(field);
    await user.type(field, "1000000001");
    expect(field).toHaveValue("1000000001");
    expect(field).toBeInvalid();
    expect(screen.getByText(/fields\.amountTooLarge/)).toBeInTheDocument();
    await user.type(field, "{Backspace}");
    await user.type(field, "0");
    expect(field).toHaveValue("1000000000");
    expect(screen.queryByText(/fields\.amountTooLarge/)).not.toBeInTheDocument();
  });

  it("keeps a zero typed after the decimal point, so 1.05 is reported as 1.05 and not 1.5", async () => {
    // A stateful parent is essential: the defect only shows when the parsed number comes back as the
    // value prop and is re-rendered into the field between keystrokes.
    const seen: Array<number> = [];
    const Parent = () => {
      const [state, setState] = React.useState<OperationInputs>(values);
      return (
        <OperationDetailsStep
          operation={operation}
          origin={origin}
          values={state}
          onChange={(next) => {
            seen.push((next.eachAmount as { numericValue: number }).numericValue);
            setState(next);
          }}
          section="amounts"
        />
      );
    };
    render(<Parent />);
    const user = userEvent.setup();
    const field = screen.getByLabelText(/fields\.eachAmount/i);
    await user.clear(field);
    await user.type(field, "1.05");
    expect(field).toHaveValue("1.05");
    expect(seen.at(-1)).toBe(1.05);

    await user.clear(field);
    await user.type(field, "0.001");
    expect(field).toHaveValue("0.001");
    expect(seen.at(-1)).toBe(0.001);

    // Amounts are stored at 3 decimal places and the server rejects finer ones (ADR 0011 D5), so a
    // fourth decimal is not typed rather than accepted and then silently blocking Next.
    await user.clear(field);
    await user.type(field, "1.0005");
    expect(field).toHaveValue("1.000");
    expect(seen.at(-1)).toBe(1);
  });

  it("stores the chosen unit on that input without touching its numeric value", async () => {
    const onChange = vi.fn();
    render(
      <OperationDetailsStep
        operation={operation}
        origin={origin}
        values={values}
        onChange={onChange}
        section="amounts"
      />,
    );
    await userEvent.setup().selectOptions(screen.getAllByTestId("unit-select")[0], "2");
    expect(onChange).toHaveBeenCalledWith(
      expect.objectContaining({
        eachAmount: { numericValue: 5, unitId: 2 },
        amountTaken: { numericValue: 10, unitId: 3 },
      }),
    );
  });

  it("reports a typed process name through onChange (controlled free-solo field)", async () => {
    const onChange = vi.fn();
    render(<OperationDetailsStep operation={processOperation} origin={origin} values={values} onChange={onChange} />);
    await userEvent.setup().type(screen.getByRole("combobox", { name: /fields\.processName/i }), "x");
    expect(onChange).toHaveBeenCalledWith(expect.objectContaining({ processName: "x" }));
  });

  it("marks a process name picked from the list as picked", async () => {
    const onChange = vi.fn();
    render(
      <OperationDetailsStep
        operation={processOperation}
        origin={origin}
        values={values}
        onChange={onChange}
        processNameOptions={["Mill"]}
      />,
    );
    const user = userEvent.setup();
    await user.click(screen.getByRole("combobox", { name: /fields\.processName/i }));
    await user.click(await screen.findByRole("option", { name: "Mill" }));
    expect(onChange).toHaveBeenLastCalledWith(expect.objectContaining({ processName: "Mill" }), { picked: true });
  });

  it("renders no remember checkbox: it lives on the summary and confirm step", () => {
    render(
      <OperationDetailsStep
        operation={processOperation}
        origin={origin}
        values={{ ...values, processName: "dna" }}
        onChange={() => undefined}
      />,
    );
    expect(screen.queryByRole("checkbox")).not.toBeInTheDocument();
  });

  it("flags an origin subsample that has an amount of 0 on the details step", () => {
    const zeroOrigin = {
      quantity: { numericValue: 0, unitId: 3 },
      quantityCategory: "volume",
    } as unknown as SubSampleModel;
    render(
      <OperationDetailsStep
        operation={processOperation}
        origin={zeroOrigin}
        values={values}
        onChange={() => undefined}
      />,
    );
    const message = screen.getByText(/originAmountZero/);
    expect(message).toBeInTheDocument();
    expect(message.closest(".MuiAlert-colorError")).not.toBeNull();
  });

  it("does not flag the origin amount when the subsample has a positive quantity", () => {
    render(
      <OperationDetailsStep operation={processOperation} origin={origin} values={values} onChange={() => undefined} />,
    );
    expect(screen.queryByText(/originAmountZero/)).not.toBeInTheDocument();
  });

  it("names each unit select after its field", () => {
    render(
      <OperationDetailsStep
        operation={operation}
        origin={origin}
        values={values}
        onChange={() => undefined}
        section="amounts"
      />,
    );
    expect(screen.getAllByRole("combobox", { name: /unitFor/ })).toHaveLength(2);
  });

  it("announces the temperature unit as part of the field's description", () => {
    render(
      <OperationDetailsStep
        operation={tempOp({})}
        origin={origin}
        values={{ storageTemp: { numericValue: -80, unitId: 8 } }}
        onChange={() => undefined}
      />,
    );
    expect(screen.getByRole("textbox", { name: /storageTemp/ })).toHaveAccessibleDescription(/temperatureUnit/);
  });

  it("shows an error on the temperature field when it exceeds the configured maximum", () => {
    const cryoOp = tempOp({ maxCelsius: -18 });
    const { rerender } = render(
      <OperationDetailsStep
        operation={cryoOp}
        origin={origin}
        values={{ storageTemp: { numericValue: -10, unitId: 8 } }}
        onChange={() => undefined}
      />,
    );
    expect(screen.getByText(/storageTempMax/)).toBeInTheDocument();

    rerender(
      <OperationDetailsStep
        operation={cryoOp}
        origin={origin}
        values={{ storageTemp: { numericValue: -80, unitId: 8 } }}
        onChange={() => undefined}
      />,
    );
    expect(screen.queryByText(/storageTempMax/)).not.toBeInTheDocument();
  });

  it("shows an error on the temperature field when it is below the configured minimum", () => {
    const reviveOp = tempOp({ minCelsius: 4 });
    const { rerender } = render(
      <OperationDetailsStep
        operation={reviveOp}
        origin={origin}
        values={{ storageTemp: { numericValue: 2, unitId: 8 } }}
        onChange={() => undefined}
      />,
    );
    expect(screen.getByText(/storageTempMin/)).toBeInTheDocument();

    rerender(
      <OperationDetailsStep
        operation={reviveOp}
        origin={origin}
        values={{ storageTemp: { numericValue: 4, unitId: 8 } }}
        onChange={() => undefined}
      />,
    );
    expect(screen.queryByText(/storageTempMin/)).not.toBeInTheDocument();
  });

  it("marks a required text field that is blank or whitespace, and clears the mark once typed", () => {
    const { rerender } = render(
      <OperationDetailsStep
        operation={nameOperation}
        origin={origin}
        values={{ ...values, processName: "   ", sampleName: "  " }}
        onChange={() => undefined}
      />,
    );
    // process name blank, sample name blank: both flagged (the sample name is enabled since a
    // whitespace process name still counts as no process name -> its own hint wins there)
    expect(screen.getAllByText(/fields\.required/)).toHaveLength(1);
    expect(screen.getByRole("combobox", { name: /fields\.processName/i })).toBeInvalid();
    rerender(
      <OperationDetailsStep
        operation={nameOperation}
        origin={origin}
        values={{ ...values, processName: "dna", sampleName: "  " }}
        onChange={() => undefined}
      />,
    );
    expect(screen.getAllByText(/fields\.required/)).toHaveLength(1);
    expect(screen.getByRole("textbox", { name: /fields\.sampleName/i })).toBeInvalid();
    rerender(
      <OperationDetailsStep
        operation={nameOperation}
        origin={origin}
        values={{ ...values, processName: "dna", sampleName: "A sample dna" }}
        onChange={() => undefined}
      />,
    );
    expect(screen.queryByText(/fields\.required/)).not.toBeInTheDocument();
  });

  it("disables the derived sample-name field with a hint until a process name is entered", () => {
    const { rerender } = render(
      <OperationDetailsStep
        operation={nameOperation}
        origin={origin}
        values={{ ...values, processName: "", sampleName: "" }}
        onChange={() => undefined}
      />,
    );
    expect(screen.getByRole("textbox", { name: /fields\.sampleName/i })).toBeDisabled();
    expect(screen.getByText(/fields\.processNameRequired/)).toBeInTheDocument();
    rerender(
      <OperationDetailsStep
        operation={nameOperation}
        origin={origin}
        values={{ ...values, processName: "dna", sampleName: "A sample dna" }}
        onChange={() => undefined}
      />,
    );
    expect(screen.getByRole("textbox", { name: /fields\.sampleName/i })).toBeEnabled();
  });
});

describe("OperationDetailsStep (amount modes)", () => {
  const poolOp = {
    ...operation,
    requiresMultiple: true,
  } as unknown as InventoryOperation;
  const poolOrigins = [
    { globalId: "SS1", name: "Vial A", quantity: { numericValue: 5, unitId: 3 }, quantityCategory: "volume" },
    { globalId: "SS2", name: "Vial B", quantity: { numericValue: 8, unitId: 3 }, quantityCategory: "volume" },
  ] as unknown as Array<SubSampleModel>;

  const renderPool = (overrides: Partial<React.ComponentProps<typeof OperationDetailsStep>> = {}) =>
    render(
      <OperationDetailsStep
        operation={poolOp}
        origin={origin}
        values={values}
        onChange={() => undefined}
        section="amounts"
        amountMode="same"
        origins={poolOrigins}
        onAmountModeChange={() => undefined}
        perSubsampleAmounts={{}}
        onPerSubsampleAmountsChange={() => undefined}
        {...overrides}
      />,
    );

  it("names the amount-mode radio group by its label", () => {
    renderPool();
    expect(screen.getByRole("radiogroup", { name: /amountMode$/ })).toBeInTheDocument();
  });

  it("flags a per-subsample amount above the maximum on that row", async () => {
    render(
      <InEnglish>
        <OperationDetailsStep
          operation={poolOp}
          origin={origin}
          values={values}
          onChange={() => undefined}
          section="amounts"
          amountMode="perSubsample"
          origins={poolOrigins}
          onAmountModeChange={() => undefined}
          perSubsampleAmounts={{ SS1: { numericValue: 1e9 + 1, unitId: 3 } }}
          onPerSubsampleAmountsChange={() => undefined}
        />
      </InEnglish>,
    );
    expect(await screen.findByRole("textbox", { name: "Vial A" })).toBeInvalid();
    expect(screen.getByText("Enter at most 1,000,000,000.")).toBeInTheDocument();
  });

  it("offers the three amount-to-take modes for a multi-origin operation", () => {
    renderPool();
    expect(screen.getAllByRole("radio")).toHaveLength(3);
  });

  it("does not show the amount-to-take radios for a single-origin operation", () => {
    render(
      <OperationDetailsStep
        operation={operation}
        origin={origin}
        values={values}
        onChange={() => undefined}
        section="amounts"
      />,
    );
    expect(screen.queryAllByRole("radio")).toHaveLength(0);
  });

  it("reports the chosen mode through onAmountModeChange", async () => {
    const onMode = vi.fn();
    renderPool({ onAmountModeChange: onMode });
    await userEvent.setup().click(screen.getByRole("radio", { name: /amountModePerSubsample/i }));
    expect(onMode).toHaveBeenCalledWith("perSubsample");
  });

  it("shows one amount field per origin in 'per subsample' mode", () => {
    renderPool({ amountMode: "perSubsample" });
    expect(screen.getByRole("textbox", { name: /Vial A/ })).toBeInTheDocument();
    expect(screen.getByRole("textbox", { name: /Vial B/ })).toBeInTheDocument();
  });

  it("flags a per-origin amount that exceeds THAT origin, naming only the offending field", async () => {
    renderPool({
      amountMode: "perSubsample",
      // Vial A holds 5, Vial B holds 8: only A is over-drawn.
      perSubsampleAmounts: { SS1: { numericValue: 9, unitId: 3 }, SS2: { numericValue: 1, unitId: 3 } },
    });
    const overDrawn = screen.getByRole("textbox", { name: /Vial A/ });
    expect(overDrawn).toBeInvalid();
    expect(screen.getByText(/amountTakenExceedsOrigin/)).toBeInTheDocument();
    expect(screen.getByRole("textbox", { name: /Vial B/ })).toBeValid();
  });

  it("reports a typed per-origin amount through onPerSubsampleAmountsChange, keeping the others", async () => {
    const user = userEvent.setup();
    const onPerSubsample = vi.fn();
    renderPool({
      amountMode: "perSubsample",
      perSubsampleAmounts: { SS2: { numericValue: 1, unitId: 3 } },
      onPerSubsampleAmountsChange: onPerSubsample,
    });
    const input = screen.getByRole("textbox", { name: /Vial A/ });
    await user.clear(input);
    await user.type(input, "2");
    expect(onPerSubsample).toHaveBeenCalledWith({
      SS1: { numericValue: 2, unitId: 3 },
      SS2: { numericValue: 1, unitId: 3 },
    });
  });

  it("flags a blank or zero per-origin amount with the reason Next is disabled", () => {
    renderPool({ amountMode: "perSubsample", perSubsampleAmounts: { SS2: { numericValue: 0, unitId: 3 } } });
    expect(screen.getByRole("textbox", { name: /Vial A/ })).toBeInvalid();
    expect(screen.getByRole("textbox", { name: /Vial B/ })).toBeInvalid();
    expect(screen.getAllByText(/amountRequired/)).toHaveLength(2);
  });

  it("names the empty origins in the empty-origin alert", async () => {
    const empty = { globalId: "SS3", name: "Vial Empty", quantity: { numericValue: 0, unitId: 3 } };
    render(
      <InEnglish>
        <OperationDetailsStep
          operation={poolOp}
          origin={poolOrigins[0]}
          origins={[poolOrigins[0], empty as unknown as SubSampleModel]}
          values={values}
          onChange={() => undefined}
        />
      </InEnglish>,
    );
    expect(await screen.findByRole("alert")).toMatchTextContent("Vial Empty");
  });

  it("flags any positive per-origin amount for an origin whose quantity was never set", () => {
    const unset = { globalId: "SS9", name: "Vial Z", quantity: null } as unknown as SubSampleModel;
    renderPool({
      amountMode: "perSubsample",
      origins: [poolOrigins[0], unset],
      perSubsampleAmounts: { SS1: { numericValue: 1, unitId: 3 }, SS9: { numericValue: 1, unitId: 3 } },
    });
    expect(screen.getByRole("textbox", { name: /Vial Z/ })).toBeInvalid();
    expect(screen.getByRole("textbox", { name: /Vial A/ })).toBeValid();
    expect(screen.getByText(/amountTakenExceedsOrigin/)).toBeInTheDocument();
  });
});

describe("OperationDetailsStep count errors and temperature unit", () => {
  const aliquot = operations.find((o) => o.key === "aliquot");
  if (!aliquot) throw new Error("the aliquot definition must exist in operations");
  const renderCount = (count: number, onChange: (v: OperationInputs) => void = () => undefined) =>
    render(
      <OperationDetailsStep
        operation={aliquot}
        origin={origin}
        values={{ ...values, count }}
        onChange={onChange}
        section="amounts"
      />,
    );
  const countField = () => screen.getByRole("textbox", { name: /fields\.count/i });

  it("marks a count above the definition's max invalid and names the allowed range", () => {
    renderCount(101);
    expect(countField()).toBeInvalid();
    expect(screen.getByText(/fields\.countRange/)).toBeInTheDocument();
  });

  it("marks a zero count invalid, and a count within range valid with no helper text", () => {
    const { rerender } = renderCount(0);
    expect(countField()).toBeInvalid();
    expect(screen.getByText(/fields\.countRange/)).toBeInTheDocument();
    rerender(
      <OperationDetailsStep
        operation={aliquot}
        origin={origin}
        values={{ ...values, count: 2 }}
        onChange={() => undefined}
        section="amounts"
      />,
    );
    expect(countField()).toBeValid();
    expect(screen.queryByText(/fields\.countRange/)).not.toBeInTheDocument();
  });

  // Stateful: the wizard feeds every edit straight back down as the value prop.
  const StatefulCount = ({ onChange }: { onChange: (values: OperationInputs) => void }) => {
    const [vals, setVals] = React.useState<OperationInputs>({ ...values, count: 1 });
    return (
      <OperationDetailsStep
        operation={aliquot}
        origin={origin}
        values={vals}
        onChange={(next) => {
          setVals(next);
          onChange(next);
        }}
        section="amounts"
      />
    );
  };
  const typedCountField = () => screen.getByRole("textbox", { name: /fields\.count/i });

  it("keeps a whole count typed with decimals on screen and reads it as that whole number", async () => {
    const user = userEvent.setup();
    const onChange = vi.fn();
    render(<StatefulCount onChange={onChange} />);
    await user.clear(typedCountField());
    await user.type(typedCountField(), "2.00");
    expect(typedCountField()).toHaveValue("2.00");
    expect(onChange).toHaveBeenLastCalledWith(expect.objectContaining({ count: 2 }));
    expect(typedCountField()).toBeValid();
  });

  it("keeps a fractional count on screen and flags it with the allowed range", async () => {
    const user = userEvent.setup();
    render(<StatefulCount onChange={() => undefined} />);
    await user.clear(typedCountField());
    await user.type(typedCountField(), "1.9");
    expect(typedCountField()).toHaveValue("1.9");
    expect(typedCountField()).toBeInvalid();
    expect(screen.getByText(/fields\.countRange/)).toBeInTheDocument();
  });

  it("leaves a cleared count empty, reports no number and flags it with the allowed range", async () => {
    const user = userEvent.setup();
    const onChange = vi.fn();
    render(<StatefulCount onChange={onChange} />);
    await user.clear(typedCountField());
    expect(typedCountField()).toHaveValue("");
    expect(onChange).toHaveBeenLastCalledWith(expect.objectContaining({ count: Number.NaN }));
    expect(typedCountField()).toBeInvalid();
    expect(screen.getByText(/fields\.countRange/)).toBeInTheDocument();
  });

  it("stores a typed temperature in Celsius (unit 8) without clamping a sub-zero value", async () => {
    const user = userEvent.setup();
    const cryoOp = tempOp({ maxCelsius: -18 });
    const onChange = vi.fn();
    render(
      <OperationDetailsStep
        operation={cryoOp}
        origin={origin}
        values={{ storageTemp: { numericValue: -80, unitId: CELSIUS_UNIT } }}
        onChange={onChange}
      />,
    );
    const input = screen.getByRole("textbox", { name: /fields\.storageTemp/i });
    await user.clear(input);
    await user.type(input, "-20");
    expect(onChange).toHaveBeenCalledWith({ storageTemp: { numericValue: -20, unitId: CELSIUS_UNIT } });
  });
});

describe("OperationDetailsStep inline field errors", () => {
  it("says a text field is too long at the field itself", async () => {
    const cryo = operations.find((o) => o.key === "cryopreserve");
    if (!cryo) throw new Error("the test config must declare cryopreserve");
    render(
      <InEnglish>
        <OperationDetailsStep
          operation={cryo}
          origin={origin}
          values={{ ...values, sampleName: "S", cryomedium: "c".repeat(251) }}
          onChange={() => undefined}
        />
      </InEnglish>,
    );
    expect(await screen.findByRole("textbox", { name: "Cryomedium" })).toBeInvalid();
    expect(screen.getByText("At most 250 characters.")).toBeInTheDocument();
  });

  const renderWith = (props: Partial<React.ComponentProps<typeof OperationDetailsStep>>) =>
    render(
      <OperationDetailsStep
        operation={operation}
        origin={origin}
        values={values}
        onChange={() => undefined}
        section="amounts"
        {...props}
      />,
    );

  it("flags an amount taken that exceeds what the origin holds, on that field", () => {
    renderWith({ values: { ...values, amountTaken: { numericValue: 11, unitId: 3 } } });
    expect(screen.getByRole("textbox", { name: /fields\.amountTaken/i })).toBeInvalid();
    expect(screen.getByText(/amountTakenExceedsOrigin/)).toBeInTheDocument();
  });

  it("tells the user an amount is needed when the field is empty or zero", () => {
    render(
      <OperationDetailsStep
        operation={operation}
        origin={origin}
        values={{ eachAmount: { numericValue: 0, unitId: 3 }, amountTaken: { numericValue: 2, unitId: 3 } }}
        onChange={() => undefined}
        section="amounts"
      />,
    );
    expect(screen.getAllByText(/fields\.amountRequired/)).toHaveLength(1);
    expect(screen.getByRole("textbox", { name: /fields\.eachAmount/i })).toBeInvalid();
  });

  it("asks for a unit when a restored amount lost its unit", () => {
    render(
      <OperationDetailsStep
        operation={operation}
        origin={origin}
        values={{ eachAmount: { numericValue: 1.25, unitId: 0 }, amountTaken: { numericValue: 2, unitId: 3 } }}
        onChange={() => undefined}
        section="amounts"
      />,
    );
    expect(screen.getAllByText(/fields\.unitRequired/)).toHaveLength(1);
    expect(screen.getByRole("textbox", { name: /fields\.eachAmount/i })).toBeInvalid();
    expect(screen.queryByText(/fields\.amountRequired/)).not.toBeInTheDocument();
  });

  it("leaves the amount-taken field clean when it is within the origin", () => {
    renderWith({});
    expect(screen.getByRole("textbox", { name: /fields\.amountTaken/i })).toBeValid();
    expect(screen.queryByText(/amountTakenExceedsOrigin/)).not.toBeInTheDocument();
  });

  it("prefers the unstorable-temperature message over the out-of-range one on the same field", () => {
    // -300 is below absolute zero AND below the configured minimum of 4.
    const reviveOp = tempOp({ minCelsius: 4, maxCelsius: 120 });
    render(
      <OperationDetailsStep
        operation={reviveOp}
        origin={origin}
        values={{ storageTemp: { numericValue: -300, unitId: CELSIUS_UNIT } }}
        onChange={() => undefined}
      />,
    );
    expect(screen.getByText(/storageTempInvalid/)).toBeInTheDocument();
    expect(screen.queryByText(/storageTempMin/)).not.toBeInTheDocument();
  });
});

describe("OperationDetailsStep sub-zero temperature entry", () => {
  const cryoOp = tempOp({ maxCelsius: -18 });

  // The wizard feeds every edit straight back down as new props, so the field has to survive that
  // round trip rather than only hold the sign in its own state.
  const Stateful = ({ onChange }: { onChange: (values: OperationInputs) => void }) => {
    const [vals, setVals] = React.useState<OperationInputs>({
      storageTemp: { numericValue: -18, unitId: CELSIUS_UNIT },
    });
    return (
      <OperationDetailsStep
        operation={cryoOp}
        origin={origin}
        values={vals}
        onChange={(next) => {
          setVals(next);
          onChange(next);
        }}
      />
    );
  };

  const tempField = () => screen.getByRole("textbox", { name: /fields\.storageTemp/i });

  it("accepts a decimal to 3 places and refuses a fourth", async () => {
    const user = userEvent.setup();
    const seen: Array<number> = [];
    render(<Stateful onChange={(v) => seen.push((v.storageTemp as { numericValue: number }).numericValue)} />);
    await user.clear(tempField());
    await user.type(tempField(), "-18.5");
    expect(tempField()).toHaveValue("-18.5");
    expect(seen.at(-1)).toBe(-18.5);
    expect(tempField()).toBeValid();
    await user.type(tempField(), "005");
    expect(tempField()).toHaveValue("-18.5005");
    expect(tempField()).toBeInvalid();
    expect(screen.getByText(/fields\.storageTempInvalid/)).toBeInTheDocument();
  });

  it("leaves the keypad default on a temperature, since the decimal keypad has no minus key", () => {
    render(<Stateful onChange={() => undefined} />);
    expect(tempField()).not.toHaveAttribute("inputmode");
  });

  it("keeps the minus sign when every digit is deleted", async () => {
    const user = userEvent.setup();
    render(<Stateful onChange={() => undefined} />);
    await user.click(tempField());
    await user.keyboard("{End}{Backspace}{Backspace}");
    expect(tempField()).toHaveValue("-");
  });

  it("reports a temperature stripped back to its sign as incomplete, not as zero", async () => {
    const user = userEvent.setup();
    const onChange = vi.fn();
    render(<Stateful onChange={onChange} />);
    await user.click(tempField());
    await user.keyboard("{End}{Backspace}{Backspace}");
    expect(onChange).toHaveBeenLastCalledWith({
      storageTemp: { numericValue: Number.NaN, unitId: CELSIUS_UNIT },
    });
  });

  it("asks for a temperature once the field is stripped back to its sign", async () => {
    const user = userEvent.setup();
    render(<Stateful onChange={() => undefined} />);
    expect(screen.queryByText(/fields\.storageTempRequired/)).not.toBeInTheDocument();
    await user.click(tempField());
    await user.keyboard("{End}{Backspace}{Backspace}");
    expect(screen.getByText(/fields\.storageTempRequired/)).toBeInTheDocument();
    expect(tempField()).toBeInvalid();
  });

  it("accepts a temperature typed minus sign first", async () => {
    const user = userEvent.setup();
    const onChange = vi.fn();
    render(<Stateful onChange={onChange} />);
    await user.clear(tempField());
    await user.type(tempField(), "-80");
    expect(tempField()).toHaveValue("-80");
    expect(onChange).toHaveBeenLastCalledWith({ storageTemp: { numericValue: -80, unitId: CELSIUS_UNIT } });
  });
});
