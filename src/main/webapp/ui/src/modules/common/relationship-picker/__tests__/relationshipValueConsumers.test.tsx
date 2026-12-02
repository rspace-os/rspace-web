import { Form, getInput, useForm } from "@formisch/react";
import { QueryClient, QueryClientProvider } from "@tanstack/react-query";
import { act, render, screen } from "@testing-library/react";
import type { ComponentProps } from "react";
import * as v from "valibot";
import { beforeEach, describe, expect, it, vi } from "vitest";
import { resolveCollectionConfig } from "@/modules/common/collection/resolveConfig";
import { RenderFields } from "@/modules/common/collection-form/RenderFields";
import type { RelationshipPicker } from "@/modules/common/relationship-picker/RelationshipPicker";
import { FilterValueInput } from "@/modules/common/table-list/components/FilterValueInput";
import type { RelationshipSource } from "../sources";

const picker = vi.hoisted(() => ({ props: undefined as ComponentProps<typeof RelationshipPicker> | undefined }));

vi.mock("@/modules/common/relationship-picker/RelationshipPicker", () => ({
  RelationshipPicker: (props: ComponentProps<typeof RelationshipPicker>) => {
    picker.props = props;
    return <output aria-label="Picker value">{props.value}</output>;
  },
}));

const source: RelationshipSource = {
  id: "fixture-locations",
  globalIdPrefix: "FX",
  normalizeValue: (value) => {
    const match = /^FX(\d+)$/i.exec(value.trim());
    return match ? `FX${Number(match[1])}` : null;
  },
  ownsValue: (value) => /^FX\d+$/i.test(value.trim()),
  search: async () => [],
  toOption: () => {
    throw new Error("unused");
  },
};

const typedValue = " FX3 , fx3,,FX03, FX4 ,FX4";

function pickerChanges(value: string) {
  const onChange = picker.props?.onChange;
  if (!onChange) throw new Error("The picker did not render");
  act(() => onChange(value));
}

beforeEach(() => {
  picker.props = undefined;
});

describe("FilterValueInput relationship values", () => {
  it("trims, drops empty items and collapses aliases of a multiple relationship filter", async () => {
    const field = resolveCollectionConfig<{ id: string; location: string }>({
      slug: "fixtures",
      idField: "id",
      useAsTitle: "id",
      labels: { singularKey: "tableListExamples:record", pluralKey: "tableListExamples:records" },
      defaultColumns: ["id"],
      fields: [
        { name: "id", type: "text", labelKey: "tableListExamples:fields.id" },
        {
          name: "location",
          type: "relationship",
          relationTo: "fixture-locations",
          hasMany: false,
          labelKey: "tableList.fields.location",
          filterPicker: { resource: "fixture-locations", identity: "globalId", globalIdPrefix: "FX" },
          capabilities: { filterOperators: ["in"] },
        },
      ],
    }).fields[1];
    const onChange = vi.fn();
    render(
      <QueryClientProvider client={new QueryClient({ defaultOptions: { queries: { retry: false } } })}>
        <FilterValueInput
          field={field}
          sources={{ "fixture-locations": source }}
          operator="in"
          value={["FX1", "FX2"]}
          number={1}
          onChange={onChange}
        />
      </QueryClientProvider>,
    );

    expect(await screen.findByRole("status", { name: "Picker value" })).toHaveTextContent("FX1,FX2");
    pickerChanges(typedValue);
    expect(onChange).toHaveBeenCalledWith(["FX3", "FX4"]);
  });
});

describe("RelationshipField values", () => {
  const config = resolveCollectionConfig<{ id: string; locationIds: number[] }>({
    slug: "relationship-values",
    idField: "id",
    labels: { singularKey: "collectionFormExamples:record", pluralKey: "collectionFormExamples:records" },
    useAsTitle: "id",
    defaultColumns: ["id"],
    fields: [
      { name: "id", type: "text", labelKey: "collectionFormExamples:fields.id", form: false },
      {
        name: "locationIds",
        type: "relationship",
        labelKey: "collectionFormExamples:fields.collaborators",
        relationTo: "fixture-locations",
        hasMany: true,
      },
    ],
  });

  function LocationsForm() {
    const form = useForm({
      schema: v.object({ id: v.string(), locationIds: v.array(v.number()) }),
      initialInput: { id: "record-1", locationIds: [1, 2] },
    });
    return (
      <Form of={form} onSubmit={() => undefined}>
        <RenderFields fields={config.fields} form={form} relationshipSources={{ "fixture-locations": source }} />
        <output aria-label="Form values">{JSON.stringify(getInput(form))}</output>
      </Form>
    );
  }

  it("trims, drops empty items and collapses aliases of a to-many relationship", async () => {
    render(<LocationsForm />);

    expect(await screen.findByRole("status", { name: "Picker value" })).toHaveTextContent("FX1,FX2");
    pickerChanges(typedValue);
    expect(screen.getByRole("status", { name: "Form values" })).toHaveTextContent(
      JSON.stringify({ id: "record-1", locationIds: [3, 4] }),
    );
  });
});
