import { type FormStore, getInput, useForm } from "@formisch/react";
import { QueryClient, QueryClientProvider } from "@tanstack/react-query";
import { render, screen, waitFor } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import * as v from "valibot";
import { describe, expect, it } from "vitest";
import { resolveCollectionConfig } from "@/modules/common/collection/resolveConfig";
import { databaseIdFromGlobalId, type RelationshipSource } from "@/modules/common/relationship-picker/sources";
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

const { fields } = resolveCollectionConfig<{ instrument: unknown }>({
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
    },
  ],
});

const forms: { current?: FormStore } = {};
function InstrumentForm({ initial }: { initial: unknown }) {
  const form = useForm({ schema: v.object({ instrument: v.unknown() }), initialInput: { instrument: initial } });
  forms.current = form;
  return (
    <QueryClientProvider client={new QueryClient({ defaultOptions: { queries: { retry: false } } })}>
      <RenderFields fields={fields} form={form} relationshipSources={{ instruments: source }} />
    </QueryClientProvider>
  );
}
const written = () => getInput(forms.current as FormStore, { path: ["instrument"] });

describe("a to-one relationship field backed by a search source", () => {
  it.each([
    ["a relationship value", { relationTo: "instruments", value: 3 }],
    ["a numeric id", "3"],
    ["a lower-case global ID", "in3"],
  ])("shows the instrument for %s", async (_, initial) => {
    render(<InstrumentForm initial={initial} />);

    await waitFor(() => expect(screen.getByRole("combobox", { name: "Instrument" })).toHaveValue("Scope 3"));
  });

  it("writes a chosen instrument as a relationship value, and a cleared one as null", async () => {
    const user = userEvent.setup();
    render(<InstrumentForm initial={{ relationTo: "instruments", value: 3 }} />);
    const picker = screen.getByRole("combobox", { name: "Instrument" });
    await waitFor(() => expect(picker).toHaveValue("Scope 3"));

    await user.clear(picker);
    await user.type(picker, "Scope");
    await user.click(await screen.findByRole("option", { name: /^Scope 5/ }));
    expect(written()).toEqual({ relationTo: "instruments", value: 5 });

    await user.click(screen.getByRole("button", { name: "common:relationshipPicker.clear" }));
    expect(written()).toBeNull();
  });
});
