import { Form, type FormStore, getInput, useForm } from "@formisch/react";
import { QueryClient, QueryClientProvider } from "@tanstack/react-query";
import { render, screen, waitFor } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import * as v from "valibot";
import { describe, expect, it, vi } from "vitest";
import { InstrumentsReference } from "@/modules/common/api/v2/generated/valibot/native";
import { resolveCollectionConfig } from "@/modules/common/collection/resolveConfig";
import { databaseIdFromGlobalId, type RelationshipSource } from "@/modules/common/relationship-picker/sources";
import type { RelationshipOption } from "@/modules/common/relationship-picker/types";
import { RenderFields } from "../RenderFields";

type Instrument = { id: number; globalId: string; name: string };
const instrument = (id: number): Instrument => ({ id, globalId: `IN${id}`, name: `Scope ${id}` });

const source: RelationshipSource = {
  id: "form-instruments",
  globalIdPrefix: "IN",
  normalizeValue: (value) => {
    const id = databaseIdFromGlobalId(value, "IN");
    return id === null ? null : `IN${id}`;
  },
  search: async () => [instrument(5)],
  resolveMany: async (values) => Object.fromEntries(values.map((value) => [value, instrument(Number(value.slice(2)))])),
  ownsValue: (value) => databaseIdFromGlobalId(value, "IN") !== null,
  toOption: (document) => {
    const { globalId, name } = document as Instrument;
    return { value: globalId, label: name };
  },
};

function instrumentFields(onOptionChange?: (option: RelationshipOption | null) => void) {
  return resolveCollectionConfig<{ instrument: unknown }>({
    slug: "bookings",
    idField: "instrument",
    useAsTitle: "instrument",
    defaultColumns: ["instrument"],
    labels: { singularKey: "collectionFormExamples:record", pluralKey: "collectionFormExamples:records" },
    fields: [
      {
        name: "instrument",
        type: "relationship",
        label: "Instrument",
        relationTo: "instruments",
        hasMany: false,
        nullable: true,
        form: { onOptionChange },
      },
    ],
  }).fields;
}

const forms: { current?: FormStore } = {};
function InstrumentForm({
  initial,
  onOptionChange,
  staticOptions,
}: {
  initial: unknown;
  onOptionChange?: (option: RelationshipOption | null) => void;
  /** Offers these options instead of searching the instrument source. */
  staticOptions?: readonly RelationshipOption[];
}) {
  const form = useForm({ schema: v.object({ instrument: v.unknown() }), initialInput: { instrument: initial } });
  forms.current = form;
  const fields = instrumentFields(onOptionChange);
  return (
    <QueryClientProvider client={new QueryClient({ defaultOptions: { queries: { retry: false } } })}>
      {staticOptions ? (
        <RenderFields fields={fields} form={form} relationshipOptions={{ instruments: staticOptions }} />
      ) : (
        <RenderFields fields={fields} form={form} relationshipSources={{ instruments: source }} />
      )}
    </QueryClientProvider>
  );
}
const written = () => getInput(forms.current as FormStore, { path: ["instrument"] });

describe("a to-one relationship field backed by a search source", () => {
  it("shows the instrument a relationship value refers to", async () => {
    render(<InstrumentForm initial={{ relationTo: "instruments", value: 3 }} />);

    await waitFor(() => expect(screen.getByRole("combobox", { name: "Instrument" })).toHaveValue("Scope 3"));
  });

  it("writes a chosen instrument as a relationship value, and a cleared one as null, reporting each option", async () => {
    const user = userEvent.setup();
    const onOptionChange = vi.fn();
    render(<InstrumentForm initial={{ relationTo: "instruments", value: 3 }} onOptionChange={onOptionChange} />);
    const picker = screen.getByRole("combobox", { name: "Instrument" });
    await waitFor(() => expect(picker).toHaveValue("Scope 3"));

    await user.clear(picker);
    await user.type(picker, "Scope");
    await user.click(await screen.findByRole("option", { name: /^Scope 5/ }));
    expect(written()).toEqual({ relationTo: "instruments", value: 5 });
    expect(onOptionChange).toHaveBeenLastCalledWith(expect.objectContaining({ value: "IN5", label: "Scope 5" }));

    await user.click(screen.getByRole("button", { name: "common:relationshipPicker.clear" }));
    expect(written()).toBeNull();
    expect(onOptionChange).toHaveBeenLastCalledWith(null);
  });
});

describe("a to-one relationship field bound to an opaque schema", () => {
  it("renders an incomplete reference as an empty picker", async () => {
    render(<InstrumentForm initial={{ relationTo: "instruments", value: undefined }} />);

    expect(await screen.findByRole("combobox", { name: "Instrument" })).toHaveValue("");
  });
});

describe("a to-one relationship field with static options", () => {
  it("writes a chosen option as a relationship value, and a cleared one as null, reporting each option", async () => {
    const user = userEvent.setup();
    const onOptionChange = vi.fn();
    const options = [
      { value: 3, label: "Scope 3" },
      { value: 5, label: "Scope 5" },
    ];
    render(<InstrumentForm initial={null} onOptionChange={onOptionChange} staticOptions={options} />);

    await user.type(screen.getByRole("combobox", { name: "Instrument" }), "Scope");
    await user.click(await screen.findByRole("option", { name: "Scope 5" }));
    expect(written()).toEqual({ relationTo: "instruments", value: 5 });
    expect(onOptionChange).toHaveBeenLastCalledWith({ value: 5, label: "Scope 5" });

    await user.click(screen.getByRole("button", { name: "common:collectionForm.actions.clear" }));
    expect(written()).toBeNull();
    expect(onOptionChange).toHaveBeenLastCalledWith(null);
  });
});

const requiredInstrumentFields = resolveCollectionConfig<{ instrument: unknown }>({
  slug: "bookings",
  idField: "instrument",
  useAsTitle: "instrument",
  defaultColumns: ["instrument"],
  labels: { singularKey: "collectionFormExamples:record", pluralKey: "collectionFormExamples:records" },
  fields: [
    {
      name: "instrument",
      type: "relationship",
      label: "Instrument",
      relationTo: "instruments",
      hasMany: false,
      required: true,
    },
  ],
}).fields;

/** Binds the field to the generated `{ relationTo, value }` schema, which Formisch stores as nested fields. */
function RequiredInstrumentForm({
  initial,
  onSubmit,
  staticOptions,
}: {
  initial?: { relationTo: "instruments"; value: number };
  onSubmit: () => void;
  staticOptions?: readonly RelationshipOption[];
}) {
  const form = useForm({
    schema: v.object({ instrument: InstrumentsReference }),
    initialInput: { instrument: initial },
  });
  return (
    <QueryClientProvider client={new QueryClient({ defaultOptions: { queries: { retry: false } } })}>
      <Form of={form} onSubmit={onSubmit}>
        {staticOptions ? (
          <RenderFields
            fields={requiredInstrumentFields}
            form={form}
            relationshipOptions={{ instruments: staticOptions }}
          />
        ) : (
          <RenderFields fields={requiredInstrumentFields} form={form} relationshipSources={{ instruments: source }} />
        )}
        <button type="submit">{"Save"}</button>
      </Form>
    </QueryClientProvider>
  );
}

/** Submit was blocked on the picker: it is marked invalid, described by its error, and focused. */
async function expectBlockedOnInstrument(onSubmit: () => void, error: string) {
  const picker = screen.getByRole("combobox", { name: "Instrument" });
  expect(await screen.findByRole("alert")).toBeVisible();
  expect(picker).toHaveAttribute("aria-invalid", "true");
  expect(picker).toHaveAccessibleDescription(error);
  expect(picker).toHaveFocus();
  expect(onSubmit).not.toHaveBeenCalled();
}

describe("a required to-one relationship field bound to an object schema", () => {
  it.each([
    ["a search source", undefined],
    ["static options", [{ value: 3, label: "Scope 3" }]],
  ])("shows the error of a picker backed by %s left empty, and focuses it on submit", async (_, staticOptions) => {
    const user = userEvent.setup();
    const onSubmit = vi.fn();
    render(<RequiredInstrumentForm onSubmit={onSubmit} staticOptions={staticOptions} />);

    await user.click(screen.getByRole("button", { name: "Save" }));

    await expectBlockedOnInstrument(
      onSubmit,
      'Invalid type: Expected "instruments" but received undefined Invalid type: Expected number but received undefined',
    );
  });

  it("shows the error of a cleared picker, and focuses it on submit", async () => {
    const user = userEvent.setup();
    const onSubmit = vi.fn();
    render(<RequiredInstrumentForm initial={{ relationTo: "instruments", value: 3 }} onSubmit={onSubmit} />);
    await waitFor(() => expect(screen.getByRole("combobox", { name: "Instrument" })).toHaveValue("Scope 3"));

    await user.click(screen.getByRole("button", { name: "common:relationshipPicker.clear" }));
    await user.click(screen.getByRole("button", { name: "Save" }));

    await expectBlockedOnInstrument(onSubmit, "Invalid type: Expected Object but received undefined");
  });
});
