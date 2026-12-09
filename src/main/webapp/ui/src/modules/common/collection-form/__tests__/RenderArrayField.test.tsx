import { useForm } from "@formisch/react";
import { render, screen } from "@testing-library/react";
import * as v from "valibot";
import { expect, it } from "vitest";
import type { StructuredFieldProps } from "@/modules/common/collection/config";
import { resolveCollectionConfig } from "@/modules/common/collection/resolveConfig";
import { dependsOn } from "../dependencies";
import { RenderFields } from "../RenderFields";

type ExampleDocument = { id: string; rows: Array<{ quantity: number }> };

function RowEditor({ disabled, id }: StructuredFieldProps<ExampleDocument>) {
  return <input id={id} type="number" disabled={disabled} />;
}

function Example({ disabled = false, readOnly = false, show = true }) {
  const form = useForm({
    schema: v.object({
      id: v.string(),
      rows: v.pipe(v.array(v.object({ quantity: v.number() })), v.minLength(2, "Add another row")),
    }),
    initialInput: { id: "1", rows: [{ quantity: 1 }] },
  });
  const fields = resolveCollectionConfig<ExampleDocument>({
    slug: "examples",
    idField: "id",
    useAsTitle: "id",
    defaultColumns: ["id"],
    labels: { singularKey: "tableListExamples:record", pluralKey: "tableListExamples:records" },
    fields: [
      { name: "id", type: "text", labelKey: "tableListExamples:fields.id", form: false },
      {
        name: "rows",
        type: "array",
        labelKey: "tableListExamples:fields.score",
        list: false,
        readOnly,
        form: {
          component: RowEditor,
          descriptionKey: "tableListExamples:fields.titleDescription",
          condition: dependsOn([], () => show),
        },
        fields: [
          {
            name: "quantity",
            type: "number",
            labelKey: "tableListExamples:fields.modified",
            required: true,
            writeConstraints: { minimum: 1, maximum: 100 },
          },
        ],
      },
    ],
  }).fields;
  return <RenderFields form={form} fields={fields} disabled={disabled} />;
}

it.each([{ disabled: true }, { readOnly: true }])("disables the custom array editor for %o", (props) => {
  render(<Example {...props} />);
  expect(screen.getByRole("spinbutton", { name: "tableListExamples:fields.score" })).toBeDisabled();
});

it("respects the array field's visibility condition", () => {
  const { rerender } = render(<Example />);
  expect(screen.getByRole("spinbutton", { name: "tableListExamples:fields.score" })).toBeVisible();
  rerender(<Example show={false} />);
  expect(screen.queryByRole("spinbutton", { name: "tableListExamples:fields.score" })).not.toBeInTheDocument();
});
