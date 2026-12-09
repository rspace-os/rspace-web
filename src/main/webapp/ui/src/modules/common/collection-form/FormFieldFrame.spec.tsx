import "@/modules/common/styles/index.css";
import { type FormStore, getInput, reset, useForm, validate } from "@formisch/react";
import { QueryClient, QueryClientProvider } from "@tanstack/react-query";
import { act, cleanup, render } from "@testing-library/react";
import * as v from "valibot";
import { afterEach, describe, expect, test } from "vitest";
import { page, userEvent } from "vitest/browser";
import { expectNoAxeViolations } from "@/__tests__/pageObjects/accessibility";
import type { StructuredFieldProps } from "@/modules/common/collection/config";
import { resolveCollectionConfig } from "@/modules/common/collection/resolveConfig";
import type { RelationshipSource } from "@/modules/common/relationship-picker/sources";
import type { ToOneRelationshipValue } from "@/modules/common/relationship-picker/types";
import { RenderFields } from "./RenderFields";

afterEach(cleanup);

type Row = { first: string; second: string };
type FrameDocument = {
  id: string;
  title: string;
  notes: string;
  score: number | null;
  modifiedAt: string | null;
  enabled: boolean;
  status: string | null;
  tier: string | null;
  size: string | null;
  ownerId: unknown;
  collaboratorIds: ToOneRelationshipValue<string>[];
  instrumentId: unknown;
  rows: Row[];
};

/** Two inputs, each with its own label: neither may inherit the outer field's wiring. */
function RowEditor({ id, describedBy, invalid, disabled }: StructuredFieldProps<FrameDocument>) {
  return (
    <div>
      <input id={id} aria-describedby={describedBy} aria-invalid={invalid || undefined} disabled={disabled} />
      <label htmlFor={`${id}-second`}>{"Second column"}</label>
      <input id={`${id}-second`} disabled={disabled} />
    </div>
  );
}

const pickerSource: RelationshipSource = {
  id: "frame-instruments",
  globalIdPrefix: "IN",
  search: async () => [],
  ownsValue: () => true,
  toOption: () => ({ value: "IN1", label: "Scope" }),
};

function wrong<TInput>(name: string) {
  return v.check<TInput, string>(() => false, `${name} is wrong`);
}
const schema = v.object({
  id: v.string(),
  title: v.pipe(v.string(), wrong<string>("Title")),
  notes: v.pipe(v.string(), wrong<string>("Notes")),
  score: v.pipe(v.nullable(v.number()), wrong<number | null>("Score")),
  modifiedAt: v.pipe(v.nullable(v.string()), wrong<string | null>("Modified")),
  enabled: v.pipe(v.boolean(), wrong<boolean>("Enabled")),
  status: v.pipe(v.nullable(v.string()), wrong<string | null>("Status")),
  tier: v.pipe(v.nullable(v.string()), wrong<string | null>("Tier")),
  size: v.pipe(v.nullable(v.string()), wrong<string | null>("Size")),
  ownerId: v.pipe(v.unknown(), wrong<unknown>("Owner")),
  collaboratorIds: v.pipe(
    v.array(v.object({ relationTo: v.string(), value: v.string() })),
    wrong<FrameDocument["collaboratorIds"]>("Collaborators"),
  ),
  instrumentId: v.pipe(v.unknown(), wrong<unknown>("Instrument")),
  rows: v.pipe(v.array(v.object({ first: v.string(), second: v.string() })), wrong<Row[]>("Rows")),
});

const describe_ = (label: string) => ({ description: `About ${label}` });
const config = resolveCollectionConfig<FrameDocument>({
  slug: "frames",
  idField: "id",
  useAsTitle: "title",
  defaultColumns: ["title"],
  labels: { singularKey: "collectionFormExamples:record", pluralKey: "collectionFormExamples:records" },
  fields: [
    { name: "id", type: "text", label: "ID", form: false },
    { name: "title", type: "text", label: "Title", form: describe_("Title") },
    { name: "notes", type: "text", label: "Notes", form: { widget: "textarea", ...describe_("Notes") } },
    { name: "score", type: "number", label: "Score", nullable: true, form: describe_("Score") },
    { name: "modifiedAt", type: "dateTime", label: "Modified", nullable: true, form: describe_("Modified") },
    { name: "enabled", type: "boolean", label: "Enabled" },
    { name: "status", type: "select", label: "Status", options: ["draft", "done"], form: describe_("Status") },
    {
      name: "tier",
      type: "select",
      label: "Tier",
      options: ["gold", "silver"],
      form: { widget: "radio", ...describe_("Tier") },
    },
    {
      name: "size",
      type: "select",
      label: "Size",
      options: ["small", "large"],
      form: { widget: "card", ...describe_("Size") },
    },
    {
      name: "ownerId",
      type: "relationship",
      label: "Owner",
      relationTo: "users",
      hasMany: false,
      form: describe_("Owner"),
    },
    {
      name: "collaboratorIds",
      type: "relationship",
      label: "Collaborators",
      relationTo: "users",
      hasMany: true,
      form: describe_("Collaborators"),
    },
    {
      name: "instrumentId",
      type: "relationship",
      label: "Instrument",
      relationTo: "instruments",
      hasMany: false,
      form: describe_("Instrument"),
    },
    {
      name: "rows",
      type: "array",
      label: "Rows",
      form: { component: RowEditor, ...describe_("Rows") },
      fields: [
        { name: "first", type: "text", label: "First" },
        { name: "second", type: "text", label: "Second" },
      ],
    },
  ],
});

let currentForm: FormStore | undefined;
function FrameForm({
  disabled = false,
  readOnly = false,
  seeded = {},
}: {
  disabled?: boolean;
  readOnly?: boolean;
  seeded?: Partial<FrameDocument>;
}) {
  const form = useForm({
    schema,
    initialInput: {
      id: "1",
      title: "A",
      notes: "B",
      score: 1,
      modifiedAt: null,
      enabled: false,
      status: null,
      tier: null,
      size: null,
      ownerId: null,
      collaboratorIds: [],
      instrumentId: null,
      rows: [],
      ...seeded,
    },
  });
  currentForm = form;
  const fields = readOnly ? config.fields.map((field) => ({ ...field, readOnly: true })) : config.fields;
  return (
    <QueryClientProvider client={new QueryClient({ defaultOptions: { queries: { retry: false } } })}>
      <RenderFields
        fields={fields}
        form={form}
        disabled={disabled}
        relationshipOptions={{ users: [{ label: "Grace", value: "u1" }] }}
        relationshipSources={{ instruments: pickerSource }}
      />
    </QueryClientProvider>
  );
}

const controls = {
  Title: () => page.getByRole("textbox", { name: "Title" }),
  Notes: () => page.getByRole("textbox", { name: "Notes" }),
  Score: () => page.getByRole("spinbutton", { name: "Score" }),
  Modified: () => page.getByLabelText("Modified"),
  Status: () => page.getByRole("combobox", { name: "Status" }),
  Tier: () => page.getByRole("radiogroup", { name: "Tier" }),
  Size: () => page.getByRole("radiogroup", { name: "Size" }),
  Owner: () => page.getByRole("combobox", { name: "Owner" }),
  Collaborators: () => page.getByRole("combobox", { name: "Collaborators" }),
  Instrument: () => page.getByRole("combobox", { name: "Instrument" }),
  Rows: () => page.getByRole("textbox", { name: "Rows" }),
};

const fieldRoot = (label: string) =>
  page.getByText(label, { exact: true }).element().closest("[data-slot=field]") as HTMLElement;

describe("collection form field frame", () => {
  test.each(Object.entries(controls))("%s is named, described and marked invalid", async (label, control) => {
    render(<FrameForm />);
    await expect.element(control()).toHaveAccessibleDescription(`About ${label}`);
    await validate(currentForm as FormStore);
    await expect.element(control()).toHaveAttribute("aria-invalid", "true");
    await expect.element(control()).toHaveAccessibleDescription(`About ${label} ${label} is wrong`);
    await expect.element(page.getByRole("alert").filter({ hasText: `${label} is wrong` })).toBeVisible();
  });

  test("the checkbox is named and marked invalid", async () => {
    render(<FrameForm />);
    await validate(currentForm as FormStore);
    await expect.element(page.getByRole("checkbox", { name: "Enabled" })).toHaveAttribute("aria-invalid", "true");
  });

  test.each([
    ["Title", controls.Title],
    ["Notes", controls.Notes],
    ["Score", controls.Score],
    ["Status", controls.Status],
    ["Owner", controls.Owner],
    ["Collaborators", controls.Collaborators],
    ["Instrument", controls.Instrument],
    ["Rows", controls.Rows],
  ])("clicking the %s label focuses its control", async (label, control) => {
    render(<FrameForm />);
    await expect.element(control()).toBeVisible();
    await userEvent.click(page.getByText(label, { exact: true }));
    await expect.element(control()).toHaveFocus();
  });

  test("clicking a choice field's label focuses its first choice", async () => {
    render(<FrameForm />);
    await userEvent.click(page.getByText("Tier", { exact: true }));
    await expect.element(page.getByRole("radio", { name: "gold" })).toHaveFocus();
    await userEvent.click(page.getByText("Enabled", { exact: true }));
    await expect.element(page.getByRole("checkbox", { name: "Enabled" })).toHaveFocus();
  });

  test.each([
    { path: "tier", option: "gold" },
    { path: "size", option: "large" },
  ])("reset clears a $path choice that started empty", async ({ path, option }) => {
    render(<FrameForm />);
    const form = currentForm as FormStore;
    const choice = page.getByRole("radio", { name: option });
    await expect.element(choice).not.toBeChecked();

    await userEvent.click(choice);
    await expect.element(choice).toBeChecked();
    expect(getInput(form, { path: [path] })).toBe(option);

    act(() => reset(form));

    await expect.element(choice).not.toBeChecked();
    expect(getInput(form, { path: [path] })).toBeNull();
  });

  test("keeps an unavailable collaborator until explicitly removed", async () => {
    const unavailable = { relationTo: "users", value: "retired-user" };
    const grace = { relationTo: "users", value: "u1" };
    render(<FrameForm seeded={{ collaboratorIds: [unavailable] }} />);

    await userEvent.fill(controls.Collaborators(), "Grace");
    await userEvent.click(page.getByRole("option", { name: "Grace", exact: true }));
    expect(getInput(currentForm as FormStore, { path: ["collaboratorIds"] })).toEqual([unavailable, grace]);

    await userEvent.keyboard("{Escape}");
    await userEvent.click(page.getByRole("button", { name: "Remove retired-user from Collaborators" }));
    expect(getInput(currentForm as FormStore, { path: ["collaboratorIds"] })).toEqual([grace]);
  });

  test("valued data attributes survive Base UI's presence attributes", async () => {
    const { rerender } = render(<FrameForm />);
    await expect.element(controls.Title()).toBeVisible();
    expect(fieldRoot("Title")).toHaveAttribute("data-invalid", "false");
    expect(fieldRoot("Title")).toHaveAttribute("data-disabled", "false");
    await validate(currentForm as FormStore);
    await expect.element(controls.Title()).toHaveAttribute("aria-invalid", "true");
    expect(fieldRoot("Title")).toHaveAttribute("data-invalid", "true");
    rerender(<FrameForm disabled />);
    expect(fieldRoot("Title")).toHaveAttribute("data-disabled", "true");
  });

  test("a read-only field is not disabled", async () => {
    render(<FrameForm readOnly />);
    await expect.element(controls.Title()).not.toBeDisabled();
    await expect.element(controls.Title()).toHaveAttribute("readonly");
    expect(fieldRoot("Title")).toHaveAttribute("data-disabled", "true");
  });

  test.each([
    {
      control: "Title",
      path: "title",
      edit: async () => {
        await userEvent.click(controls.Title());
        await userEvent.keyboard("changed");
      },
    },
    {
      control: "Score",
      path: "score",
      edit: async () => {
        await userEvent.click(controls.Score());
        await userEvent.keyboard("{ArrowUp}9");
      },
    },
    {
      control: "Modified",
      path: "modifiedAt",
      edit: async () => {
        (controls.Modified().element() as HTMLInputElement).focus();
        await userEvent.keyboard("{ArrowUp}");
      },
    },
    {
      control: "Status",
      path: "status",
      edit: async () => {
        await userEvent.click(controls.Status(), { force: true });
        await userEvent.keyboard("{ArrowDown}{ArrowDown}{Enter}");
      },
    },
    {
      control: "Size",
      path: "size",
      edit: async () => {
        await userEvent.click(page.getByRole("radio", { name: "large" }), { force: true });
      },
    },
    {
      control: "Owner",
      path: "ownerId",
      edit: async () => {
        await userEvent.click(controls.Owner(), { force: true });
        await userEvent.keyboard("{Backspace}{Escape}");
      },
    },
  ] as const)("a read-only $control control keeps its value through an edit", async ({ path, edit }) => {
    const seeded = {
      title: "A",
      score: 1,
      modifiedAt: "2026-08-17T10:00:00.000Z",
      status: "draft",
      size: "small",
      ownerId: { relationTo: "users", value: "u1" },
    } as const;
    render(<FrameForm readOnly seeded={seeded} />);
    await expect.element(controls.Title()).toBeVisible();

    await edit();

    expect(getInput(currentForm as FormStore, { path: [path] })).toEqual(seeded[path]);
  });

  test("a read-only relationship control shows the option its write reference names", async () => {
    render(<FrameForm readOnly seeded={{ ownerId: { relationTo: "users", value: "u1" } }} />);

    await expect.element(controls.Owner()).toHaveValue("Grace");
  });

  test("passes accessibility checks with every control invalid, including a custom array editor", async () => {
    render(<FrameForm />);
    await validate(currentForm as FormStore);
    await expect.element(controls.Rows()).toHaveAttribute("aria-invalid", "true");

    await expectNoAxeViolations();
  });

  test("a multi-input editor keeps each input's own label and id", async () => {
    render(<FrameForm />);
    await validate(currentForm as FormStore);
    const second = page.getByRole("textbox", { name: "Second column" });
    await expect.element(second).toBeVisible();
    expect(second.element()).not.toHaveAttribute("aria-invalid");
    expect(second.element()).not.toHaveAttribute("aria-describedby");
    expect(second.element().id).toMatch(/-second$/);
  });

  test("a combobox trigger keeps its own name inside the field", async () => {
    render(<FrameForm />);
    await expect.element(page.getByRole("button", { name: "Show options for Status" })).toBeVisible();
  });
});
