import { insert, remove, setInput } from "@formisch/react";
import { act, render, screen } from "@testing-library/react";
import { Component, type ReactNode } from "react";
import * as v from "valibot";
import { afterEach, describe, expect, it } from "vitest";
import { silenceConsole } from "@/__tests__/helpers/silenceConsole";
import type { FieldFormConfig } from "@/modules/common/collection/config";
import { resolveCollectionConfig } from "@/modules/common/collection/resolveConfig";
import type { CollectionFormSchema } from "../collectionFormSchema";
import { dependsOn } from "../dependencies";
import { RenderFields } from "../RenderFields";
import type { FormFieldConfig } from "../RenderFields.types";
import { useCollectionForm } from "../useCollectionForm";

type Data = {
  id: string;
  status: string;
  notes: string;
  target: string;
  tags: string[];
  details: { level: string };
};

const schema = v.object({
  id: v.string(),
  status: v.string(),
  notes: v.string(),
  target: v.string(),
  tags: v.array(v.string()),
  details: v.object({ level: v.string() }),
});
const initialInput: Data = {
  id: "1",
  status: "show",
  notes: "",
  target: "",
  tags: ["a", "b"],
  details: { level: "low" },
};

function fields(target: FieldFormConfig<Data, "text" | "textarea" | "time"> | undefined) {
  return resolveCollectionConfig<Data>({
    slug: "dependencies",
    idField: "id",
    useAsTitle: "id",
    defaultColumns: ["id"],
    labels: { singularKey: "tableListExamples:record", pluralKey: "tableListExamples:records" },
    fields: [
      { name: "id", type: "text", labelKey: "tableListExamples:fields.id", form: false },
      { name: "target", type: "text", label: "Target", form: target },
    ],
  }).fields;
}

const forms: { current?: ReturnType<typeof useCollectionForm<typeof schema>>["form"] } = {};

function Harness({
  formFields,
  formSchema = schema,
  withSchema = true,
}: {
  formFields: readonly FormFieldConfig<Data>[];
  formSchema?: CollectionFormSchema;
  withSchema?: boolean;
}) {
  const { form, schema: bound } = useCollectionForm({ schema: formSchema as typeof schema, initialInput });
  forms.current = form;
  return <RenderFields form={form} schema={withSchema ? bound : undefined} fields={formFields} />;
}

class Boundary extends Component<{ children: ReactNode }, { message: string | null }> {
  state = { message: null };
  static getDerivedStateFromError(error: Error) {
    return { message: error.message };
  }
  render() {
    return this.state.message ? <p role="alert">{this.state.message}</p> : this.props.children;
  }
}

const target = () => screen.queryByRole("textbox", { name: "Target" });
const change = (path: [keyof Data], input: unknown) =>
  act(() => setInput(forms.current as never, { path, input } as never));

afterEach(() => {
  forms.current = undefined;
});

describe("declared condition dependencies", () => {
  it("re-evaluates a condition for its own key and not for another", () => {
    const evaluations = { count: 0 };
    render(
      <Harness
        formFields={fields({
          condition: dependsOn(["status"], ({ data }) => {
            evaluations.count++;
            return data.status === "show";
          }),
        })}
      />,
    );
    const before = evaluations.count;
    change(["notes"], "unrelated");
    expect(evaluations.count).toBe(before);
    change(["status"], "hide");
    expect(evaluations.count).toBe(before + 1);
    expect(target()).not.toBeInTheDocument();
  });

  it("follows its own value and a sibling independently", () => {
    render(
      <Harness
        formFields={fields({
          condition: dependsOn(["status"], ({ data, value }) => data.status === "show" && value !== "hide"),
        })}
      />,
    );
    change(["target"], "hide");
    expect(target()).not.toBeInTheDocument();
    change(["target"], "shown");
    expect(target()).toBeInTheDocument();
    change(["status"], "hide");
    expect(target()).not.toBeInTheDocument();
  });

  it("keeps hook order across key list changes", () => {
    const condition = (keys: readonly ("status" | "notes")[]) =>
      fields({ condition: { keys, when: ({ data }) => data.status !== "hide" && data.notes !== "hide" } });
    const { rerender } = render(<Harness formFields={condition([])} />);
    for (const keys of [["status"], ["status", "notes"], ["notes", "status"], ["notes"], []] as const) {
      rerender(<Harness formFields={condition(keys)} />);
      expect(target()).toBeInTheDocument();
    }
    rerender(<Harness formFields={condition(["notes", "status"])} />);
    change(["notes"], "hide");
    expect(target()).not.toBeInTheDocument();
  });

  it("follows nested edits and item removal in an object or array dependency", () => {
    render(
      <Harness
        formFields={fields({
          condition: dependsOn(
            ["tags", "details"],
            ({ data }) => data.tags?.length === 2 && data.details?.level === "low",
          ),
        })}
      />,
    );
    act(() => setInput(forms.current as never, { path: ["details", "level"], input: "high" } as never));
    expect(target()).not.toBeInTheDocument();
    act(() => setInput(forms.current as never, { path: ["details", "level"], input: "low" } as never));
    expect(target()).toBeInTheDocument();
    act(() => remove(forms.current as never, { path: ["tags"], at: 0 } as never));
    expect(target()).not.toBeInTheDocument();
    act(() => insert(forms.current as never, { path: ["tags"], initialInput: "c" } as never));
    expect(target()).toBeInTheDocument();
  });

  it("hides and shows a section by its group condition", () => {
    const [, targetField] = fields(undefined);
    render(
      <Harness
        formFields={[
          {
            type: "section",
            labelKey: "tableListExamples:record",
            fields: [targetField],
            condition: dependsOn<Data, ["status"]>(["status"], ({ data }) => data.status === "show"),
          },
        ]}
      />,
    );
    expect(target()).toBeInTheDocument();
    change(["status"], "hide");
    expect(target()).not.toBeInTheDocument();
    change(["status"], "show");
    expect(target()).toBeInTheDocument();
  });

  describe("checked against the form schema", () => {
    it.each([
      ["a key absent from the schema", { keys: ["missing"], when: () => true }, true],
      ["a declared external key the schema lacks", { keys: ["status", "external"], when: () => true }, true],
      ["a key with no schema passed", { keys: ["status"], when: () => true }, false],
    ])("throws for %s", (_, condition, withSchema) => {
      silenceConsole(["error"], [/Condition depends on|RenderFields needs the form schema|The above error/]);
      render(
        <Boundary>
          <Harness formFields={fields({ condition })} withSchema={withSchema} />
        </Boundary>,
      );
      expect(screen.getByRole("alert")).toHaveTextContent(
        withSchema
          ? `Condition depends on ${condition.keys.at(-1)}, which the form schema has no field for`
          : "RenderFields needs the form schema to check condition dependencies",
      );
    });

    it("keeps the schema the form was created from when a later render passes another", () => {
      silenceConsole(["error"], [/Condition depends on|The above error/]);
      const { rerender } = render(
        <Boundary>
          <Harness formFields={fields(undefined)} />
        </Boundary>,
      );
      rerender(
        <Boundary>
          <Harness
            formSchema={v.object({ ...schema.entries, added: v.string() })}
            formFields={fields({ condition: { keys: ["added"], when: () => true } })}
          />
        </Boundary>,
      );
      expect(screen.getByRole("alert")).toHaveTextContent(
        "Condition depends on added, which the form schema has no field for",
      );
    });
  });

  it("types the data a condition reads from its declared keys", () => {
    resolveCollectionConfig<Data>({
      slug: "typed",
      idField: "id",
      useAsTitle: "id",
      defaultColumns: ["id"],
      labels: { singularKey: "tableListExamples:record", pluralKey: "tableListExamples:records" },
      fields: [
        { name: "id", type: "text", labelKey: "tableListExamples:fields.id" },
        {
          name: "target",
          type: "text",
          label: "Target",
          form: {
            condition: dependsOn(["status", "notes"], ({ data }) => {
              const declared: [string | undefined, string | undefined] = [data.status, data.notes];
              // @ts-expect-error `target` is not a declared key.
              return declared.length === 2 && data.target === undefined;
            }),
          },
        },
      ],
    });
  });
});
