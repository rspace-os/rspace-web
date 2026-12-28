import { render, screen } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import * as v from "valibot";
import { describe, expect, it } from "vitest";
import type { FieldConfig } from "@/modules/common/collection/config";
import { resolveCollectionConfig } from "@/modules/common/collection/resolveConfig";
import { dependsOn, optionsDependOn } from "../dependencies";
import { RenderFields } from "../RenderFields";
import { useCollectionForm } from "../useCollectionForm";

type RenderedData = {
  id: string;
  status: string;
  notes: string;
  conditional: string;
  selection: string;
  enabled: boolean;
};

const renderedSchema = v.object({
  id: v.string(),
  status: v.string(),
  notes: v.string(),
  conditional: v.string(),
  selection: v.string(),
  enabled: v.boolean(),
});

function resolvedFields(fields: readonly FieldConfig<RenderedData>[]) {
  return resolveCollectionConfig<RenderedData>({
    slug: "reactivity",
    idField: "id",
    useAsTitle: "id",
    defaultColumns: ["id"],
    labels: { singularKey: "tableListExamples:record", pluralKey: "tableListExamples:records" },
    fields: [{ name: "id", type: "text", labelKey: "tableListExamples:fields.id", form: false }, ...fields],
  }).fields;
}

function ConditionalRowHarness({ evaluations }: { evaluations: { count: number } }) {
  const { form, schema } = useCollectionForm({
    schema: renderedSchema,
    initialInput: { id: "1", status: "show", notes: "", conditional: "", selection: "", enabled: true },
  });
  const fields = resolvedFields([
    { name: "status", type: "text", labelKey: "tableListExamples:fields.status" },
    { name: "notes", type: "text", labelKey: "tableListExamples:fields.notes" },
    { name: "conditional", type: "text", labelKey: "tableListExamples:fields.draft" },
  ]);
  const row = {
    type: "row" as const,
    fields: fields.filter((field) => field.name === "conditional"),
    condition: dependsOn<RenderedData, ["status"]>(["status"], ({ data }) => {
      evaluations.count++;
      return data.status === "show";
    }),
  };
  return (
    <RenderFields
      form={form}
      schema={schema}
      fields={[...fields.filter((field) => field.name !== "conditional"), row]}
    />
  );
}

function SelectWithoutDisabledHarness({ optionReads }: { optionReads: { count: number } }) {
  const { form, schema } = useCollectionForm({
    schema: renderedSchema,
    initialInput: { id: "1", status: "", notes: "", conditional: "", selection: "", enabled: true },
  });
  const fields = resolvedFields([
    { name: "notes", type: "text", labelKey: "tableListExamples:fields.notes" },
    {
      name: "selection",
      type: "select",
      labelKey: "tableListExamples:fields.published",
      options: ["First", "Second"],
    },
  ]);
  const selectionField = fields.find((field) => field.name === "selection");
  if (selectionField?.type !== "select") throw new Error("Expected a select field");
  Object.defineProperty(selectionField, "options", {
    get: () => {
      optionReads.count++;
      return ["First", "Second"];
    },
  });

  return <RenderFields form={form} schema={schema} fields={fields} />;
}

function SelectWithDisabledOptionHarness() {
  const { form, schema } = useCollectionForm({
    schema: renderedSchema,
    initialInput: { id: "1", status: "", notes: "", conditional: "", selection: "", enabled: true },
  });
  const fields = resolvedFields([
    { name: "enabled", type: "boolean", labelKey: "tableListExamples:fields.enabled" },
    {
      name: "selection",
      type: "select",
      labelKey: "tableListExamples:fields.published",
      options: ["Available", "Locked"],
      form: {
        isOptionDisabled: optionsDependOn(["enabled"], (option, data) => option === "Locked" && !data.enabled),
      },
    },
  ]);

  return <RenderFields form={form} schema={schema} fields={fields} />;
}

describe("RenderFields form data reactivity", () => {
  it("keeps a conditional row quiet for unrelated edits and follows its dependency", async () => {
    const user = userEvent.setup();
    const evaluations = { count: 0 };
    render(<ConditionalRowHarness evaluations={evaluations} />);

    const before = evaluations.count;
    await user.type(screen.getByRole("textbox", { name: "tableListExamples:fields.notes" }), "hello");
    expect(evaluations.count - before).toBe(0);
    expect(screen.getByRole("textbox", { name: "tableListExamples:fields.draft" })).toBeInTheDocument();

    await user.clear(screen.getByRole("textbox", { name: "tableListExamples:fields.status" }));
    expect(screen.queryByRole("textbox", { name: "tableListExamples:fields.draft" })).not.toBeInTheDocument();
  });

  it("does not re-render a select without option disabling when an unrelated field changes", async () => {
    const user = userEvent.setup();
    const optionReads = { count: 0 };
    render(<SelectWithoutDisabledHarness optionReads={optionReads} />);

    const before = optionReads.count;
    expect(before).toBeGreaterThan(0);
    await user.type(screen.getByRole("textbox", { name: "tableListExamples:fields.notes" }), "hello");
    expect(optionReads.count - before).toBe(0);
  });

  it("updates a select option's disabled state when its dependency changes", async () => {
    const user = userEvent.setup();
    render(<SelectWithDisabledOptionHarness />);
    const enabled = screen.getByRole("checkbox", { name: "tableListExamples:fields.enabled" });
    const lockedOption = async () => {
      if (!screen.queryByRole("option", { name: "Locked" })) {
        await user.click(screen.getByRole("combobox", { name: "tableListExamples:fields.published" }));
      }
      return screen.findByRole("option", { name: "Locked" });
    };

    expect(await lockedOption()).not.toHaveAttribute("aria-disabled", "true");
    await user.click(enabled);
    expect(await lockedOption()).toHaveAttribute("aria-disabled", "true");
    await user.click(enabled);
    expect(await lockedOption()).not.toHaveAttribute("aria-disabled", "true");
  });
});
